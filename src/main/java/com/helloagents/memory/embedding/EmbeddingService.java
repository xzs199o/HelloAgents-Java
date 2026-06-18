package com.helloagents.memory.embedding;

/**
 * 嵌入服务接口 — 将文本转换为向量表示。
 * <p>
 * 对应 Python: {@code hello_agents/memory/embedding.py EmbeddingService}
 */
public interface EmbeddingService {

    /**
     * 将文本编码为向量。
     *
     * @param text 输入文本
     * @return float 数组向量
     */
    float[] embed(String text);

    /**
     * 获取向量维度。
     */
    int getDimension();

    /**
     * 获取服务提供商名称。
     */
    String getProviderName();

    /**
     * 检查服务是否可用。
     */
    boolean isAvailable();
}
