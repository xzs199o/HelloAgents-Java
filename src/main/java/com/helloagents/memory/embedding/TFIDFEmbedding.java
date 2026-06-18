package com.helloagents.memory.embedding;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * TF-IDF 嵌入服务 — 本地轻量级兜底方案。
 * <p>
 * 对应 Python: {@code hello_agents/memory/embedding.py TFIDFEmbedding}
 * <p>
 * 基于词频统计生成稀疏向量，无需外部依赖。
 * 精度不如 Ollama/百炼，但永远可用。
 */
public class TFIDFEmbedding implements EmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(TFIDFEmbedding.class);

    /** 全局词频（IDF 计算用） */
    private final Map<String, Double> idfMap;

    /** 文档总数 */
    private int totalDocs;

    /** 固定向量维度（使用 vocabulary 大小） */
    private final int dimension;

    /** 词汇表 */
    private final List<String> vocabulary;

    public TFIDFEmbedding() {
        this(256);
    }

    public TFIDFEmbedding(int dimension) {
        this.dimension = dimension;
        this.idfMap = new HashMap<>();
        this.vocabulary = new ArrayList<>();
        this.totalDocs = 0;
        log.info("🧬 TFIDFEmbedding 初始化, dim={}", dimension);
    }

    @Override
    public float[] embed(String text) {
        if (text == null || text.isBlank()) {
            return new float[dimension];
        }

        // 分词
        String[] terms = tokenize(text);
        Map<String, Integer> tf = new HashMap<>();
        for (String term : terms) {
            if (term.length() >= 2) {
                tf.merge(term, 1, Integer::sum);
            }
        }

        // 更新全局词频（增量学习）
        synchronized (this) {
            totalDocs++;
            for (String term : tf.keySet()) {
                idfMap.merge(term, 1.0, Double::sum);
            }
            rebuildVocabulary();
        }

        // 计算 TF-IDF 向量
        float[] vector = new float[dimension];
        int maxFreq = tf.values().stream().mapToInt(Integer::intValue).max().orElse(1);

        for (int i = 0; i < Math.min(vocabulary.size(), dimension); i++) {
            String term = vocabulary.get(i);
            Integer termFreq = tf.get(term);
            if (termFreq != null) {
                double tfValue = (double) termFreq / maxFreq;
                double idf = Math.log1p((double) totalDocs / (1 + idfMap.getOrDefault(term, 0.0)));
                vector[i] = (float) (tfValue * idf);
            }
        }

        // L2 归一化
        double norm = 0.0;
        for (float v : vector) norm += v * v;
        norm = Math.sqrt(norm);
        if (norm > 0) {
            for (int i = 0; i < vector.length; i++) vector[i] /= norm;
        }

        return vector;
    }

    @Override
    public int getDimension() {
        return dimension;
    }

    @Override
    public String getProviderName() {
        return "tfidf";
    }

    @Override
    public boolean isAvailable() {
        return true; // TF-IDF 永远可用
    }

    /**
     * 简单分词器。
     */
    private String[] tokenize(String text) {
        return text.toLowerCase()
                .replaceAll("[^a-zA-Z0-9\\u4e00-\\u9fff]", " ")
                .split("\\s+");
    }

    /**
     * 按 IDF 降序重建词汇表。
     */
    private void rebuildVocabulary() {
        vocabulary.clear();
        idfMap.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .limit(dimension)
                .forEach(e -> vocabulary.add(e.getKey()));
    }
}
