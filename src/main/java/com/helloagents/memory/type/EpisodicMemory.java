package com.helloagents.memory.type;

import com.helloagents.memory.MemoryItem;
import com.helloagents.memory.MemoryType;
import com.helloagents.memory.config.MemoryConfig;
import com.helloagents.memory.embedding.EmbeddingService;
import com.helloagents.memory.retriever.MemoryRetriever;
import com.helloagents.memory.storage.DocumentStore;
import com.helloagents.memory.storage.VectorStore;
import com.helloagents.memory.store.MemoryStore;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 情景记忆实现 — SQLite + Qdrant 混合存储。
 * <p>
 * 对应 Python: {@code hello_agents/memory/types/episodic.py EpisodicMemory}
 * <p>
 * 架构：
 * <ul>
 *   <li>SQLite — 结构化数据（事件记录、会话索引、时间戳）</li>
 *   <li>Qdrant — 向量存储（语义检索）</li>
 *   <li>评分公式：(向量相似度 × 0.8 + 时间近因性 × 0.2) × 重要性权重</li>
 * </ul>
 */
public class EpisodicMemory extends BaseMemory {

    private static final String EPISODES_COLLECTION = "episodes";

    private final DocumentStore docStore;
    private final VectorStore vectorStore;
    private final EmbeddingService embeddingService;
    private final boolean storageEnabled;

    /** 会话 ID → 记忆 ID 列表的索引 */
    private final Map<String, List<String>> sessionIndex;

    public EpisodicMemory(MemoryConfig config, MemoryStore store) {
        this(config, store, null, null, null);
    }

    /**
     * 完整构造函数 — 接入 SQLite + Qdrant 持久化。
     */
    public EpisodicMemory(MemoryConfig config, MemoryStore store,
                          DocumentStore docStore, VectorStore vectorStore,
                          EmbeddingService embeddingService) {
        super(config, store, embeddingService);
        this.sessionIndex = new HashMap<>();
        this.docStore = docStore;
        this.vectorStore = vectorStore;
        this.embeddingService = embeddingService;
        this.storageEnabled = docStore != null && vectorStore != null && embeddingService != null;

        if (storageEnabled) {
            docStore.initialize();
            vectorStore.ensureCollection();
        }
    }

    @Override
    public String getTypeName() { return "episodic"; }

    @Override
    public String add(MemoryItem item) {
        // 更新会话索引
        String sessionId = item.getSessionId() != null ? item.getSessionId() : "default";
        sessionIndex.computeIfAbsent(sessionId, k -> new ArrayList<>()).add(item.getId());

        if (storageEnabled) {
            // 1. 生成向量
            float[] vector = embeddingService.embed(item.getContent());

            // 2. 存 Qdrant（向量 + payload）
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("memory_id", item.getId());
            payload.put("user_id", item.getUserId());
            payload.put("session_id", sessionId);
            payload.put("importance", item.getImportance());
            payload.put("timestamp", item.getTimestamp().toString());
            if (item.getMetadata() != null) {
                payload.putAll(item.getMetadata());
            }
            vectorStore.upsert(item.getId(), vector, payload);

            // 3. 存 SQLite（结构化数据）
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("id", item.getId());
            data.put("content", item.getContent());
            data.put("importance", item.getImportance());
            data.put("user_id", item.getUserId());
            data.put("session_id", sessionId);
            data.put("timestamp", item.getTimestamp().toString());
            docStore.save(EPISODES_COLLECTION, item.getId(), data);
        }

        return store.add(item);
    }

    @Override
    public List<MemoryItem> retrieve(String query, int limit, Map<String, Object> kwargs) {
        if (limit <= 0) limit = config.getDefaultRetrievalLimit();
        int expandedLimit = limit * config.getRetrievalExpansionFactor();

        double minImportance = kwargs != null && kwargs.containsKey("min_importance")
                ? ((Number) kwargs.get("min_importance")).doubleValue()
                : config.getDefaultMinImportance();

        if (storageEnabled && embeddingService.isAvailable()) {
            // === 持久化检索路径（Qdrant + SQLite）===
            return retrieveFromBackend(query, limit, expandedLimit, kwargs);
        } else {
            // === 回退：纯内存检索 ===
            return retrieveFromMemory(query, limit, minImportance, kwargs);
        }
    }

    /**
     * Qdrant + SQLite 检索。
     */
    private List<MemoryItem> retrieveFromBackend(String query, int limit,
                                                  int expandedLimit, Map<String, Object> kwargs) {
        // 1. 生成查询向量
        float[] queryVector = embeddingService.embed(query);

        // 2. Qdrant 向量搜索 — 按 userId + sessionId 双字段过滤
        Map<String, Object> filter = new LinkedHashMap<>();
        if (kwargs != null && kwargs.containsKey("user_id")) {
            filter.put("user_id", kwargs.get("user_id"));
        }
        if (kwargs != null && kwargs.containsKey("session_id")) {
            filter.put("session_id", kwargs.get("session_id"));
        }

        List<VectorStore.ScoredVector> hits = vectorStore.search(queryVector, expandedLimit, filter);

        // 3. 评分排序
        List<ScoredEpisode> scored = new ArrayList<>();
        for (VectorStore.ScoredVector hit : hits) {
            float vectorScore = hit.score();
            double recencyScore = MemoryRetriever.calculateRecencyScore(
                    hit.payload() != null && hit.payload().containsKey("timestamp")
                            ? LocalDateTime.parse(hit.payload().get("timestamp").toString())
                            : LocalDateTime.now());
            double importance = hit.payload() != null && hit.payload().containsKey("importance")
                    ? Double.parseDouble(hit.payload().get("importance").toString())
                    : 0.5;

            double baseRelevance = vectorScore * (1 - config.getRecencyWeight())
                    + recencyScore * config.getRecencyWeight();
            double importanceWeight = config.getBaseImportanceWeight()
                    + importance * config.getImportanceBonusFactor();
            double finalScore = baseRelevance * importanceWeight;

            // 从 SQLite 获取完整内容
            String content = "";
            if (docStore != null) {
                var docOpt = docStore.getById(EPISODES_COLLECTION, hit.id());
                if (docOpt.isPresent()) {
                    content = docOpt.get().getOrDefault("content", "").toString();
                }
            }

            MemoryItem item = MemoryItem.builder()
                    .id(hit.id())
                    .content(content)
                    .memoryType(MemoryType.EPISODIC)
                    .importance(importance)
                    .build();

            scored.add(new ScoredEpisode(item, finalScore));
        }

        scored.sort((a, b) -> Double.compare(b.score, a.score));
        return scored.stream().limit(limit).map(e -> e.item).collect(Collectors.toList());
    }

    /**
     * 纯内存回退检索。
     */
    private List<MemoryItem> retrieveFromMemory(String query, int limit,
                                                 double minImportance, Map<String, Object> kwargs) {
        List<MemoryItem> allEpisodic = store.getByType(MemoryType.EPISODIC);
        List<MemoryItem> filtered = applyStructuredFilter(allEpisodic, kwargs);

        var scoredResult = retriever.computeHybridScores(filtered, query.toLowerCase());

        List<ScoredEpisode> episodeScores = new ArrayList<>();
        for (var entry : scoredResult.entries) {
            double vectorSim = entry.score;
            double recencyScore = MemoryRetriever.calculateRecencyScore(entry.item.getTimestamp());
            double importance = entry.item.getImportance();

            double baseRelevance = vectorSim * (1 - config.getRecencyWeight())
                    + recencyScore * config.getRecencyWeight();
            double importanceWeight = config.getBaseImportanceWeight()
                    + importance * config.getImportanceBonusFactor();
            double finalScore = baseRelevance * importanceWeight;

            episodeScores.add(new ScoredEpisode(entry.item, finalScore));
        }

        episodeScores.sort((a, b) -> Double.compare(b.score, a.score));
        return episodeScores.stream().limit(limit).map(e -> e.item).collect(Collectors.toList());
    }

    /**
     * 结构化过滤：按 session_id、时间范围等过滤。
     */
    private List<MemoryItem> applyStructuredFilter(List<MemoryItem> items, Map<String, Object> kwargs) {
        if (kwargs == null || kwargs.isEmpty()) return items;
        List<MemoryItem> result = new ArrayList<>(items);

        if (kwargs.containsKey("session_id")) {
            String targetSession = String.valueOf(kwargs.get("session_id"));
            result.removeIf(item -> !targetSession.equals(item.getSessionId()));
        }
        if (kwargs.containsKey("start_time")) {
            LocalDateTime start = LocalDateTime.parse(String.valueOf(kwargs.get("start_time")));
            result.removeIf(item -> item.getTimestamp().isBefore(start));
        }
        if (kwargs.containsKey("end_time")) {
            LocalDateTime end = LocalDateTime.parse(String.valueOf(kwargs.get("end_time")));
            result.removeIf(item -> item.getTimestamp().isAfter(end));
        }
        return result;
    }

    /**
     * 按会话 ID 检索记忆。
     */
    public List<MemoryItem> retrieveBySession(String sessionId) {
        List<String> ids = sessionIndex.get(sessionId);
        if (ids == null) return List.of();
        return ids.stream()
                .map(id -> store.getById(id).orElse(null))
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(MemoryItem::getTimestamp))
                .collect(Collectors.toList());
    }

    private record ScoredEpisode(MemoryItem item, double score) {}
}
