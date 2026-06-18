package com.helloagents.memory.type;

import com.helloagents.memory.MemoryItem;
import com.helloagents.memory.MemoryType;
import com.helloagents.memory.config.MemoryConfig;
import com.helloagents.memory.embedding.EmbeddingService;
import com.helloagents.memory.retriever.MemoryRetriever;
import com.helloagents.memory.storage.VectorStore;
import com.helloagents.memory.store.MemoryStore;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 感知记忆实现 — 按模态分离的多 Qdrant 集合存储。
 * <p>
 * 对应 Python: {@code hello_agents/memory/types/perceptual.py PerceptualMemory}
 * <p>
 * 架构：
 * <ul>
 *   <li>按模态分离的 Qdrant 集合（text / image / audio）</li>
 *   <li>同模态和跨模态检索</li>
 *   <li>评分公式：(向量相似度 × 0.8 + 时间近因性 × 0.2) × 重要性权重</li>
 * </ul>
 */
public class PerceptualMemory extends BaseMemory {

    private static final String COLLECTION_TEXT = "perceptual_text";
    private static final String COLLECTION_IMAGE = "perceptual_image";
    private static final String COLLECTION_AUDIO = "perceptual_audio";

    private static final Set<String> IMAGE_EXTENSIONS = Set.of(".png", ".jpg", ".jpeg", ".gif", ".bmp", ".webp", ".svg");
    private static final Set<String> AUDIO_EXTENSIONS = Set.of(".mp3", ".wav", ".flac", ".aac", ".ogg", ".m4a");
    private static final Set<String> VIDEO_EXTENSIONS = Set.of(".mp4", ".avi", ".mov", ".mkv", ".webm");
    private static final Set<String> TEXT_EXTENSIONS = Set.of(".txt", ".md", ".pdf", ".doc", ".docx", ".csv", ".json", ".xml");

    private final Map<String, VectorStore> vectorStores;
    private final EmbeddingService embeddingService;
    private final boolean storageEnabled;

    public PerceptualMemory(MemoryConfig config, MemoryStore store) {
        this(config, store, null, null);
    }

    /**
     * 完整构造函数 — 接入多 Qdrant 集合。
     *
     * @param vectorStores    按模态名称索引的 VectorStore 映射
     * @param embeddingService 嵌入服务
     */
    public PerceptualMemory(MemoryConfig config, MemoryStore store,
                            Map<String, VectorStore> vectorStores,
                            EmbeddingService embeddingService) {
        super(config, store, embeddingService);
        this.vectorStores = vectorStores;
        this.embeddingService = embeddingService;
        this.storageEnabled = vectorStores != null && !vectorStores.isEmpty() && embeddingService != null;

        if (storageEnabled) {
            for (VectorStore vs : vectorStores.values()) {
                vs.ensureCollection();
            }
        }
    }

    @Override
    public String getTypeName() { return "perceptual"; }

    @Override
    public String add(MemoryItem item) {
        Map<String, Object> meta = new LinkedHashMap<>(item.getMetadata());

        // 推断模态
        String modality;
        if (meta.containsKey("modality")) {
            modality = String.valueOf(meta.get("modality"));
        } else {
            String filePath = meta.containsKey("raw_data") ? String.valueOf(meta.get("raw_data")) : null;
            modality = inferModality(item.getContent(), filePath);
        }
        meta.put("modality", modality);

        MemoryItem enriched = MemoryItem.builder()
                .id(item.getId())
                .content(item.getContent())
                .memoryType(item.getMemoryType())
                .importance(item.getImportance())
                .timestamp(item.getTimestamp())
                .sessionId(item.getSessionId())
                .metadata(meta)
                .build();

        // 持久化到对应模态的 Qdrant 集合
        if (storageEnabled && embeddingService.isAvailable()) {
            float[] vector = embeddingService.embed(item.getContent());
            String collectionKey = getCollectionKey(modality);

            VectorStore store = vectorStores.get(collectionKey);
            if (store != null) {
                Map<String, Object> payload = new LinkedHashMap<>(meta);
                payload.put("memory_id", item.getId());
                payload.put("user_id", item.getUserId());
                payload.put("modality", modality);
                payload.put("importance", item.getImportance());
                payload.put("timestamp", item.getTimestamp().toString());
                store.upsert(item.getId(), vector, payload);
            }
        }

        return this.store.add(enriched);
    }

    @Override
    public List<MemoryItem> retrieve(String query, int limit, Map<String, Object> kwargs) {
        if (limit <= 0) limit = config.getDefaultRetrievalLimit();

        String targetModality = kwargs != null ? (String) kwargs.get("target_modality") : null;
        String queryModality = kwargs != null ? (String) kwargs.get("query_modality") : "text";
        double minImportance = kwargs != null && kwargs.containsKey("min_importance")
                ? ((Number) kwargs.get("min_importance")).doubleValue()
                : config.getDefaultMinImportance();

        if (storageEnabled && embeddingService.isAvailable()) {
            return retrieveFromBackend(query, limit, targetModality, queryModality, kwargs);
        } else {
            return retrieveFromMemory(query, limit, targetModality, minImportance);
        }
    }

    /**
     * Qdrant 检索。
     */
    private List<MemoryItem> retrieveFromBackend(String query, int limit,
                                                  String targetModality, String queryModality,
                                                  Map<String, Object> kwargs) {
        float[] queryVector = embeddingService.embed(query);
        List<ScoredPerceptual> scored = new ArrayList<>();

        // 确定要搜索的集合
        List<String> targetCollections;
        if (targetModality != null && !targetModality.isBlank()) {
            targetCollections = List.of(getCollectionKey(targetModality));
        } else {
            targetCollections = new ArrayList<>(vectorStores.keySet());
        }

        for (String collectionKey : targetCollections) {
            VectorStore vs = vectorStores.get(collectionKey);
            if (vs == null) continue;

            Map<String, Object> filter = new LinkedHashMap<>();
            filter.put("memory_type", "perceptual");
            if (kwargs != null && kwargs.containsKey("user_id")) {
                filter.put("user_id", kwargs.get("user_id"));
            }

            List<VectorStore.ScoredVector> hits = vs.search(queryVector, limit * 2, filter);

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

                // 从内存获取完整内容
                String content = "";
                var opt = store.getById(hit.id());
                if (opt.isPresent()) content = opt.get().getContent();

                scored.add(new ScoredPerceptual(
                        MemoryItem.builder().id(hit.id()).content(content)
                                .memoryType(MemoryType.PERCEPTUAL).importance(importance).build(),
                        finalScore));
            }
        }

        scored.sort((a, b) -> Double.compare(b.score, a.score));
        return scored.stream().limit(limit).map(s -> s.item).collect(Collectors.toList());
    }

    /**
     * 纯内存回退检索。
     */
    private List<MemoryItem> retrieveFromMemory(String query, int limit,
                                                  String targetModality, double minImportance) {
        List<MemoryItem> allPerceptual = store.getByType(MemoryType.PERCEPTUAL);
        List<MemoryItem> filtered;
        if (targetModality != null && !targetModality.isBlank()) {
            filtered = allPerceptual.stream()
                    .filter(item -> targetModality.equals(item.getMetadataValue("modality")))
                    .collect(Collectors.toList());
        } else {
            filtered = allPerceptual;
        }

        if (filtered.isEmpty()) return List.of();

        var scoredResult = retriever.computeHybridScores(filtered, query.toLowerCase());

        List<ScoredPerceptual> scored = new ArrayList<>();
        for (var entry : scoredResult.entries) {
            double vectorScore = entry.score;
            double recencyScore = MemoryRetriever.calculateRecencyScore(entry.item.getTimestamp());
            double importance = entry.item.getImportance();

            double baseRelevance = vectorScore * (1 - config.getRecencyWeight())
                    + recencyScore * config.getRecencyWeight();
            double importanceWeight = config.getBaseImportanceWeight()
                    + importance * config.getImportanceBonusFactor();
            double finalScore = baseRelevance * importanceWeight;

            scored.add(new ScoredPerceptual(entry.item, finalScore));
        }

        scored.sort((a, b) -> Double.compare(b.score, a.score));
        return scored.stream().limit(limit).map(s -> s.item).collect(Collectors.toList());
    }

    /**
     * 获取模态对应的 Qdrant 集合键名。
     */
    private String getCollectionKey(String modality) {
        return switch (modality.toLowerCase()) {
            case "image" -> COLLECTION_IMAGE;
            case "audio" -> COLLECTION_AUDIO;
            default -> COLLECTION_TEXT;
        };
    }

    /**
     * 推断模态类型。
     */
    public static String inferModality(String content, String filePath) {
        if (filePath != null) {
            String lower = filePath.toLowerCase();
            if (IMAGE_EXTENSIONS.stream().anyMatch(lower::endsWith)) return "image";
            if (AUDIO_EXTENSIONS.stream().anyMatch(lower::endsWith)) return "audio";
            if (VIDEO_EXTENSIONS.stream().anyMatch(lower::endsWith)) return "video";
            if (TEXT_EXTENSIONS.stream().anyMatch(lower::endsWith)) return "text";
        }

        if (content != null) {
            String lower = content.toLowerCase();
            if (lower.contains("截图") || lower.contains("图像") || lower.contains("图片")
                    || lower.contains("screenshot") || lower.contains("image")) return "image";
            if (lower.contains("音频") || lower.contains("录音") || lower.contains("语音")
                    || lower.contains("audio") || lower.contains("speech")) return "audio";
            if (lower.contains("视频") || lower.contains("video")) return "video";
        }
        return "text";
    }

    private record ScoredPerceptual(MemoryItem item, double score) {}
}
