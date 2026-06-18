package com.helloagents.tools.builtin.rag;

import com.helloagents.memory.embedding.EmbeddingService;
import com.helloagents.memory.embedding.TFIDFEmbedding;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * 统一文本嵌入器 — 多后端自动切换的嵌入服务。
 * <p>
 * 策略：
 * <ol>
 *   <li><b>百炼 API</b>（DashScope）— 首选，需 DASHSCOPE_API_KEY</li>
 *   <li><b>Ollama 本地</b> — 次选，需安装 Ollama</li>
 *   <li><b>TF-IDF</b> — 兜底，永远可用</li>
 * </ol>
 */
public class TextEmbedder implements EmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(TextEmbedder.class);

    public static final int DEFAULT_DIMENSION = 384;

    private final EmbeddingService primaryEmbedder;
    private final EmbeddingService fallbackEmbedder;
    private final int dimension;

    public TextEmbedder() { this(null, null); }

    public TextEmbedder(EmbeddingService primary, EmbeddingService fallback) {
        this.fallbackEmbedder = fallback != null ? fallback : new TFIDFEmbedding(DEFAULT_DIMENSION);
        this.primaryEmbedder = primary != null ? primary : detectBestEmbedder();
        this.dimension = this.primaryEmbedder != null
                ? this.primaryEmbedder.getDimension()
                : this.fallbackEmbedder.getDimension();
    }

    private EmbeddingService detectBestEmbedder() {
        // 1. 百炼 API
        String dashScopeKey = System.getenv("DASHSCOPE_API_KEY");
        if (dashScopeKey != null && !dashScopeKey.isBlank()) {
            try {
                BailianEmbedding bailian = new BailianEmbedding(dashScopeKey);
                if (bailian.isAvailable()) return bailian;
            } catch (Exception e) { log.debug("[RAG] 百炼不可用: {}", e.getMessage()); }
        }
        // 2. Ollama 本地
        try {
            Class<?> clazz = Class.forName("com.helloagents.memory.embedding.OllamaEmbedding");
            EmbeddingService ollama = (EmbeddingService) clazz.getConstructor().newInstance();
            if (ollama.isAvailable()) return ollama;
        } catch (Exception e) { log.debug("[RAG] Ollama 不可用: {}", e.getMessage()); }
        // 3. TF-IDF 兜底
        log.info("[RAG] 无可用外部嵌入器，使用 TF-IDF 兜底");
        return null;
    }

    @Override
    public float[] embed(String text) {
        if (text == null || text.isBlank()) return new float[dimension];
        String processed = preprocessForEmbedding(text);
        try {
            if (primaryEmbedder != null) {
                float[] result = primaryEmbedder.embed(processed);
                if (result != null && result.length > 0 && !isZeroVector(result)) return result;
            }
        } catch (Exception e) { log.warn("[RAG] 主嵌入器失败: {}", e.getMessage()); }
        return fallbackEmbedder.embed(processed);
    }

    public List<float[]> embedBatch(List<String> texts, int batchSize) {
        List<float[]> results = new ArrayList<>();
        for (int i = 0; i < texts.size(); i += batchSize) {
            List<String> batch = texts.subList(i, Math.min(i + batchSize, texts.size()));
            for (String text : batch) results.add(embed(text));
        }
        return results;
    }

    @Override public int getDimension() { return dimension; }
    @Override public String getProviderName() {
        return primaryEmbedder != null ? primaryEmbedder.getProviderName() : fallbackEmbedder.getProviderName();
    }
    @Override public boolean isAvailable() { return true; }

    /** 预处理 Markdown 文本以提高嵌入质量。 */
    public static String preprocessForEmbedding(String text) {
        if (text == null || text.isBlank()) return text;
        text = text.replaceAll("```[a-z]*\\n[\\s\\S]*?\\n```", " [代码块] ");
        text = text.replaceAll("`[^`]+`", " code ");
        text = text.replaceAll("\\[([^\\]]+)\\]\\([^)]+\\)", "$1");
        text = text.replaceAll("!\\[[^\\]]*\\]\\([^)]+\\)", "");
        text = text.replaceAll("^#{1,6}\\s+", "");
        text = text.replaceAll("\\*\\*|__|\\*|_", "");
        text = text.replaceAll("\\n{3,}", "\n\n");
        return text.strip();
    }

    private boolean isZeroVector(float[] vector) {
        for (float v : vector) if (Math.abs(v) > 1e-6) return false;
        return true;
    }
}
