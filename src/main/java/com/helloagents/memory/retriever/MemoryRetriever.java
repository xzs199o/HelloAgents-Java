package com.helloagents.memory.retriever;

import com.helloagents.memory.MemoryItem;
import com.helloagents.memory.MemoryType;
import com.helloagents.memory.config.MemoryConfig;
import com.helloagents.memory.embedding.EmbeddingService;
import com.helloagents.memory.store.MemoryStore;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 记忆检索器 — 基于真实 Embedding 的语义检索 + 关键词补充 + 时间衰减。
 * <p>
 * 对应 Python: {@code hello_agents/memory/retriever.py MemoryRetriever}
 * <p>
 * 使用 OllamaEmbedding（或 TF-IDF 兜底）生成真实向量，
 * 通过余弦相似度计算语义相关性，辅以关键词匹配。
 */
public class MemoryRetriever {

    private final MemoryStore store;
    private final MemoryConfig config;
    private final EmbeddingService embeddingService;

    public MemoryRetriever(MemoryStore store, MemoryConfig config) {
        this(store, config, null);
    }

    public MemoryRetriever(MemoryStore store, MemoryConfig config, EmbeddingService embeddingService) {
        this.store = store;
        this.config = config;
        this.embeddingService = embeddingService;
    }

    /**
     * 混合检索入口。
     *
     * @param query         查询文本
     * @param limit         返回数量上限
     * @param memoryTypes   过滤的记忆类型（null 表示全部）
     * @param minImportance 最低重要性
     * @param userId        用户 ID（可选，非 null 时按 userId 过滤）
     * @return 按综合评分降序排列的记忆列表
     */
    public List<MemoryItem> retrieve(String query, int limit,
                                     List<MemoryType> memoryTypes, double minImportance,
                                     String userId) {
        List<MemoryItem> candidates = new ArrayList<>();
        if (memoryTypes != null && !memoryTypes.isEmpty()) {
            for (MemoryType type : memoryTypes) {
                candidates.addAll(store.getByType(type));
            }
        } else {
            for (MemoryType type : MemoryType.values()) {
                candidates.addAll(store.getByType(type));
            }
        }

        // 按 userId 过滤（非 null 时）
        if (userId != null) {
            candidates = candidates.stream()
                    .filter(m -> userId.equals(m.getUserId()))
                    .collect(Collectors.toList());
        }

        List<MemoryItem> filtered = candidates.stream()
                .filter(m -> m.getImportance() >= minImportance)
                .collect(Collectors.toList());

        if (filtered.isEmpty()) return List.of();

        String queryLower = query.toLowerCase();
        ScoredResult scored = computeHybridScores(filtered, queryLower);

        return scored.items.stream()
                .limit(limit > 0 ? limit : config.getDefaultRetrievalLimit())
                .collect(Collectors.toList());
    }

    /**
     * 混合检索入口（无 userId 过滤）。
     */
    public List<MemoryItem> retrieve(String query, int limit,
                                     List<MemoryType> memoryTypes, double minImportance) {
        return retrieve(query, limit, memoryTypes, minImportance, null);
    }

    /**
     * 计算混合评分结果。
     * <p>
     * 主路径：真实 Embedding 语义向量 + 余弦相似度（当 EmbeddingService 可用时）
     * 回退路径：关键词匹配（当 EmbeddingService 不可用时）
     * 两种路径都叠加时间衰减和重要性权重。
     */
    public ScoredResult computeHybridScores(List<MemoryItem> items, String queryLower) {
        if (embeddingService != null && embeddingService.isAvailable()) {
            return computeWithEmbedding(items, queryLower);
        }
        return computeWithKeywordOnly(items, queryLower);
    }

    /**
     * 使用真实 Embedding + 余弦相似度计算语义分数。
     */
    private ScoredResult computeWithEmbedding(List<MemoryItem> items, String queryLower) {
        float[] queryVec = embeddingService.embed(queryLower);
        double queryNorm = l2Norm(queryVec);
        if (queryNorm == 0) return computeWithKeywordOnly(items, queryLower);

        List<ScoredEntry> scored = new ArrayList<>();

        for (MemoryItem item : items) {
            float[] itemVec = embeddingService.embed(item.getContent());
            double cosineSim = cosineSimilarity(queryVec, itemVec, queryNorm);

            // 关键词匹配作为补充
            double keywordScore = computeKeywordScore(queryLower, item.getContent().toLowerCase());

            // 语义为主，关键词补充
            double baseRelevance = cosineSim * config.getVectorScoreWeight()
                    + keywordScore * (1 - config.getVectorScoreWeight());

            double timeDecay = computeTimeDecay(item.getTimestamp());
            double importanceWeight = config.getBaseImportanceWeight()
                    + item.getImportance() * config.getImportanceBonusFactor();

            double finalScore = baseRelevance * timeDecay * importanceWeight;
            if (finalScore > 0) {
                scored.add(new ScoredEntry(item, finalScore));
            }
        }

        scored.sort((a, b) -> Double.compare(b.score, a.score));
        return new ScoredResult(
                scored.stream().map(e -> e.item).collect(Collectors.toList()),
                scored);
    }

    /**
     * 仅使用关键词匹配（Embedding 不可用时的兜底）。
     */
    private ScoredResult computeWithKeywordOnly(List<MemoryItem> items, String queryLower) {
        List<ScoredEntry> scored = new ArrayList<>();
        for (MemoryItem item : items) {
            double keywordScore = computeKeywordScore(queryLower, item.getContent().toLowerCase());
            if (keywordScore <= 0) continue;

            double timeDecay = computeTimeDecay(item.getTimestamp());
            double importanceWeight = config.getBaseImportanceWeight()
                    + item.getImportance() * config.getImportanceBonusFactor();
            double finalScore = keywordScore * timeDecay * importanceWeight;

            scored.add(new ScoredEntry(item, finalScore));
        }

        scored.sort((a, b) -> Double.compare(b.score, a.score));
        return new ScoredResult(
                scored.stream().map(e -> e.item).collect(Collectors.toList()),
                scored);
    }

    /**
     * 计算余弦相似度。
     */
    private double cosineSimilarity(float[] a, float[] b, double normA) {
        double normB = l2Norm(b);
        if (normA == 0 || normB == 0) return 0;

        double dot = 0;
        int len = Math.min(a.length, b.length);
        for (int i = 0; i < len; i++) {
            dot += a[i] * b[i];
        }
        return dot / (normA * normB);
    }

    private double l2Norm(float[] vec) {
        double sum = 0;
        for (float v : vec) sum += v * v;
        return Math.sqrt(sum);
    }

    /**
     * 关键词匹配分数（基于查询词在内容中的覆盖率）。
     */
    private double computeKeywordScore(String queryLower, String contentLower) {
        if (queryLower.isBlank()) return 0;
        String[] queryTerms = queryLower.split("\\s+");
        double matchCount = 0;
        double totalWeight = 0;

        for (String qt : queryTerms) {
            if (qt.length() < 2) continue;
            totalWeight++;
            if (contentLower.contains(qt)) {
                matchCount++;
            }
        }

        // 完全包含查询加分
        if (contentLower.contains(queryLower)) {
            matchCount += 2;
            totalWeight += 1;
        }

        return totalWeight > 0 ? matchCount / (totalWeight + 1) : 0;
    }

    /**
     * 计算时间衰减因子。
     * <p>
     * 使用指数衰减模型：exp(-0.1 * ageHours / 24)，最低保持 0.1。
     */
    private double computeTimeDecay(LocalDateTime timestamp) {
        if (timestamp == null) return 0.5;
        long ageHours = ChronoUnit.HOURS.between(timestamp, LocalDateTime.now());
        if (ageHours < 0) ageHours = 0;

        double decayFactor = 0.1;
        double recency = Math.exp(-decayFactor * ageHours / 24.0);
        return Math.max(0.1, recency);
    }

    /**
     * 计算时间近因性得分（0~1），用于情景/感知记忆的外部调用。
     */
    public static double calculateRecencyScore(LocalDateTime timestamp) {
        if (timestamp == null) return 0.5;
        long ageHours = ChronoUnit.HOURS.between(timestamp, LocalDateTime.now());
        if (ageHours < 0) ageHours = 0;
        double recency = Math.exp(-0.1 * ageHours / 24.0);
        return Math.max(0.1, recency);
    }

    // ==================== 内部类 ====================

    public static class ScoredEntry {
        public final MemoryItem item;
        public final double score;
        public ScoredEntry(MemoryItem item, double score) {
            this.item = item;
            this.score = score;
        }
    }

    public static class ScoredResult {
        public final List<MemoryItem> items;
        public final List<ScoredEntry> entries;

        public ScoredResult(List<MemoryItem> items, List<ScoredEntry> entries) {
            this.items = items;
            this.entries = entries;
        }
    }
}
