package com.helloagents.memory.type;

import com.helloagents.memory.MemoryItem;
import com.helloagents.memory.MemoryType;
import com.helloagents.memory.config.MemoryConfig;
import com.helloagents.memory.embedding.EmbeddingService;
import com.helloagents.memory.storage.GraphStore;
import com.helloagents.memory.storage.VectorStore;
import com.helloagents.memory.store.MemoryStore;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 语义记忆实现 — Neo4j + Qdrant 混合存储。
 * <p>
 * 对应 Python: {@code hello_agents/memory/types/semantic.py SemanticMemory}
 * <p>
 * 架构：
 * <ul>
 *   <li>Neo4j — 知识图谱（实体节点 + 关系）</li>
 *   <li>Qdrant — 向量存储（语义检索）</li>
 *   <li>评分公式：(向量相似度 × 0.7 + 图相似度 × 0.3) × 重要性权重</li>
 * </ul>
 */
public class SemanticMemory extends BaseMemory {

    private static final String SEMANTIC_COLLECTION = "semantic_memories";

    /** 实体缓存 (entityId → Entity) */
    private final Map<String, Entity> entities;

    /** 关系列表 */
    private final List<Relation> relations;

    private final GraphStore graphStore;
    private final VectorStore vectorStore;
    private final EmbeddingService embeddingService;
    private final boolean storageEnabled;

    public SemanticMemory(MemoryConfig config, MemoryStore store) {
        this(config, store, null, null, null);
    }

    /**
     * 完整构造函数 — 接入 Neo4j + Qdrant。
     */
    public SemanticMemory(MemoryConfig config, MemoryStore store,
                          GraphStore graphStore, VectorStore vectorStore,
                          EmbeddingService embeddingService) {
        super(config, store, embeddingService);
        this.entities = new HashMap<>();
        this.relations = new ArrayList<>();
        this.graphStore = graphStore;
        this.vectorStore = vectorStore;
        this.embeddingService = embeddingService;
        this.storageEnabled = graphStore != null && vectorStore != null && embeddingService != null;

        if (storageEnabled) {
            graphStore.initialize();
            vectorStore.ensureCollection();
        }
    }

    @Override
    public String getTypeName() { return "semantic"; }

    @Override
    public String add(MemoryItem item) {
        // 1. 提取实体和关系
        ExtractionResult extraction = extractEntitiesAndRelations(item.getContent());

        // 2. 存储实体和关系到 Neo4j（如果启用）
        if (storageEnabled) {
            graphStore.saveMemoryNode(item.getId(), item.getContent(), item.getImportance(), item.getMetadata());

            for (Entity entity : extraction.entities) {
                graphStore.saveEntity(entity.entityId, entity.name, entity.type);
                graphStore.linkMemoryToEntity(item.getId(), entity.entityId);
            }
            for (Relation relation : extraction.relations) {
                graphStore.saveRelation(relation.sourceId, relation.targetId,
                        relation.relationType, item.getId());
            }

            // 3. 生成向量并存入 Qdrant
            float[] vector = embeddingService.embed(item.getContent());
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("memory_id", item.getId());
            payload.put("user_id", item.getUserId());
            payload.put("importance", item.getImportance());
            payload.put("entities", extraction.entities.stream().map(e -> e.entityId).toList());
            payload.put("entity_count", extraction.entities.size());
            vectorStore.upsert(item.getId(), vector, payload);
        }

        // 4. 内存缓存
        for (Entity entity : extraction.entities) {
            entities.put(entity.entityId, entity);
        }
        relations.addAll(extraction.relations);

        // 5. 将实体信息存入元数据
        Map<String, Object> meta = new LinkedHashMap<>(item.getMetadata());
        meta.put("entities", extraction.entities.stream().map(e -> e.entityId).toList());
        meta.put("entity_count", extraction.entities.size());
        meta.put("relation_count", extraction.relations.size());

        MemoryItem enriched = MemoryItem.builder()
                .id(item.getId())
                .content(item.getContent())
                .memoryType(item.getMemoryType())
                .importance(item.getImportance())
                .timestamp(item.getTimestamp())
                .sessionId(item.getSessionId())
                .metadata(meta)
                .build();

        return store.add(enriched);
    }

    @Override
    public List<MemoryItem> retrieve(String query, int limit, Map<String, Object> kwargs) {
        if (limit <= 0) limit = config.getDefaultRetrievalLimit();
        int expandedLimit = limit * config.getRetrievalExpansionFactor();

        if (storageEnabled && embeddingService.isAvailable()) {
            return retrieveFromBackend(query, limit, expandedLimit, kwargs);
        } else {
            return retrieveFromMemory(query, limit, expandedLimit);
        }
    }

    /**
     * Neo4j + Qdrant 混合检索。
     */
    private List<MemoryItem> retrieveFromBackend(String query, int limit, int expandedLimit,
                                                   Map<String, Object> kwargs) {
        // 1. Qdrant 向量检索 — 按 userId 过滤
        Map<String, Object> filter = new LinkedHashMap<>();
        if (kwargs != null && kwargs.containsKey("user_id")) {
            filter.put("user_id", kwargs.get("user_id"));
        }

        float[] queryVector = embeddingService.embed(query);
        List<VectorStore.ScoredVector> vectorHits = vectorStore.search(queryVector, expandedLimit, filter.isEmpty() ? null : filter);

        // 2. Neo4j 图检索（提取查询中的实体名）
        String queryLower = query.toLowerCase();
        Set<String> matchedEntityNames = new HashSet<>();
        for (Entity entity : entities.values()) {
            if (queryLower.contains(entity.name.toLowerCase())) {
                matchedEntityNames.add(entity.name);
            }
        }
        List<MemoryItem> graphResults = graphStore != null && !matchedEntityNames.isEmpty()
                ? graphStore.findRelatedMemories(matchedEntityNames, expandedLimit)
                : List.of();

        // 3. 合并评分
        return combineAndRank(vectorHits, graphResults, limit);
    }

    /**
     * 纯内存回退检索。
     */
    private List<MemoryItem> retrieveFromMemory(String query, int limit, int expandedLimit) {
        List<MemoryItem> allSemantic = store.getByType(MemoryType.SEMANTIC);
        List<MemoryItem> vectorResults = retriever.retrieve(query, expandedLimit,
                List.of(MemoryType.SEMANTIC), config.getDefaultMinImportance());
        List<MemoryItem> graphResults = graphSearch(query, expandedLimit);
        return combineAndRankFromMemory(vectorResults, graphResults, limit);
    }

    /**
     * 合并 Qdrant 向量结果 + Neo4j 图结果，混合排序。
     */
    private List<MemoryItem> combineAndRank(List<VectorStore.ScoredVector> vectorHits,
                                             List<MemoryItem> graphResults, int limit) {
        Map<String, CombinedEntry> combined = new LinkedHashMap<>();

        double maxVectorScore = vectorHits.isEmpty() ? 1.0 : vectorHits.getFirst().score();
        for (VectorStore.ScoredVector hit : vectorHits) {
            float score = hit.score();
            double vectorScore = maxVectorScore > 0 ? score / maxVectorScore : 0;
            combined.put(hit.id(), new CombinedEntry(hit.id(), vectorScore, 0.0));
        }

        double maxGraphScore = graphResults.isEmpty() ? 1.0 : graphResults.size();
        for (int i = 0; i < graphResults.size(); i++) {
            MemoryItem item = graphResults.get(i);
            double graphScore = maxGraphScore > 0 ? (1.0 - i / maxGraphScore) : 0;
            combined.computeIfAbsent(item.getId(), k -> new CombinedEntry(item.getId(), 0.0, 0.0))
                    .graphScore = Math.max(combined.get(item.getId()).graphScore, graphScore);
        }

        List<ScoredSemantic> scored = new ArrayList<>();
        for (CombinedEntry entry : combined.values()) {
            double baseRelevance = entry.vectorScore * config.getVectorScoreWeight()
                    + entry.graphScore * config.getGraphScoreWeight();
            // 获取重要性（从内存缓存或默认）
            double importance = 0.5;
            MemoryItem memoryItem = null;
            var opt = store.getById(entry.memoryId);
            if (opt.isPresent()) {
                memoryItem = opt.get();
                importance = memoryItem.getImportance();
            }
            double importanceWeight = config.getBaseImportanceWeight()
                    + importance * config.getImportanceBonusFactor();
            double finalScore = baseRelevance * importanceWeight;

            if (memoryItem != null) {
                scored.add(new ScoredSemantic(memoryItem, finalScore));
            }
        }

        scored.sort((a, b) -> Double.compare(b.score, a.score));
        return scored.stream().limit(limit).map(s -> s.item).collect(Collectors.toList());
    }

    /**
     * 内存版合并排序（原实现升级）。
     */
    private List<MemoryItem> combineAndRankFromMemory(List<MemoryItem> vectorResults,
                                                       List<MemoryItem> graphResults, int limit) {
        Map<String, CombinedEntry> combined = new LinkedHashMap<>();

        for (int i = 0; i < vectorResults.size(); i++) {
            MemoryItem item = vectorResults.get(i);
            double score = 1.0 - (i / (double) Math.max(vectorResults.size(), 1));
            combined.put(item.getId(), new CombinedEntry(item.getId(), score, 0.0));
        }
        for (int i = 0; i < graphResults.size(); i++) {
            MemoryItem item = graphResults.get(i);
            double graphScore = 1.0 - (i / (double) Math.max(graphResults.size(), 1));
            combined.computeIfAbsent(item.getId(), k -> new CombinedEntry(item.getId(), 0.0, 0.0))
                    .graphScore = Math.max(combined.get(item.getId()).graphScore, graphScore);
        }

        List<ScoredSemantic> scored = new ArrayList<>();
        for (CombinedEntry entry : combined.values()) {
            var opt = store.getById(entry.memoryId);
            if (opt.isEmpty()) continue;
            MemoryItem item = opt.get();
            double baseRelevance = entry.vectorScore * config.getVectorScoreWeight()
                    + entry.graphScore * config.getGraphScoreWeight();
            double importanceWeight = config.getBaseImportanceWeight()
                    + item.getImportance() * config.getImportanceBonusFactor();
            scored.add(new ScoredSemantic(item, baseRelevance * importanceWeight));
        }

        scored.sort((a, b) -> Double.compare(b.score, a.score));
        return scored.stream().limit(limit).map(s -> s.item).collect(Collectors.toList());
    }

    private List<MemoryItem> graphSearch(String query, int limit) {
        if (entities.isEmpty() || relations.isEmpty()) return List.of();
        String queryLower = query.toLowerCase();
        Set<String> matchedEntityIds = new HashSet<>();
        for (Entity entity : entities.values()) {
            if (queryLower.contains(entity.name.toLowerCase())) {
                matchedEntityIds.add(entity.entityId);
            }
        }
        if (matchedEntityIds.isEmpty()) return List.of();

        Set<String> relatedMemoryIds = new HashSet<>();
        for (Relation rel : relations) {
            if (matchedEntityIds.contains(rel.sourceId) || matchedEntityIds.contains(rel.targetId)) {
                relatedMemoryIds.add(rel.memoryId);
            }
        }

        return relatedMemoryIds.stream()
                .map(id -> store.getById(id).orElse(null))
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    private ExtractionResult extractEntitiesAndRelations(String content) {
        List<Entity> extractedEntities = new ArrayList<>();
        List<Relation> extractedRelations = new ArrayList<>();
        if (content == null || content.isBlank()) return new ExtractionResult(extractedEntities, extractedRelations);

        String[] parts = content.split("[，。,．.！!？?；;：:\n\t]");
        for (String part : parts) {
            String trimmed = part.trim();
            if (trimmed.length() > 1 && trimmed.length() < 20) {
                String entityId = "ent_" + UUID.randomUUID().toString().substring(0, 8);
                extractedEntities.add(new Entity(entityId, trimmed, "concept"));
                if (extractedEntities.size() > 1) {
                    Entity prev = extractedEntities.get(extractedEntities.size() - 2);
                    Entity curr = extractedEntities.get(extractedEntities.size() - 1);
                    String relationId = "rel_" + UUID.randomUUID().toString().substring(0, 8);
                    extractedRelations.add(new Relation(relationId, prev.entityId, curr.entityId,
                            "related_to", content));
                }
            }
        }
        return new ExtractionResult(extractedEntities, extractedRelations);
    }

    // ==================== 内部类 ====================

    public record Entity(String entityId, String name, String type) {}
    public record Relation(String relationId, String sourceId, String targetId,
                           String relationType, String memoryId) {}
    private record ExtractionResult(List<Entity> entities, List<Relation> relations) {}

    private static class CombinedEntry {
        final String memoryId;
        double vectorScore;
        double graphScore;
        CombinedEntry(String memoryId, double vectorScore, double graphScore) {
            this.memoryId = memoryId;
            this.vectorScore = vectorScore;
            this.graphScore = graphScore;
        }
    }

    private record ScoredSemantic(MemoryItem item, double score) {}
}
