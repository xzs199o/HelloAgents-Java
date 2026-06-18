package com.helloagents.memory.embedding;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Ollama 本地嵌入服务 — 调用 {@code http://localhost:11434/api/embeddings}。
 * <p>
 * 对应 Python: {@code hello_agents/memory/embedding.py OllamaEmbedding}
 * <p>
 * 使用 nomic-embed-text 模型，返回 768 维向量。
 * 零成本、离线可用，适合开发阶段。
 */
public class OllamaEmbedding implements EmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(OllamaEmbedding.class);

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private final String baseUrl;
    private final String model;
    private final int dimension;
    private volatile Boolean available;

    public OllamaEmbedding() {
        this("http://localhost:11434", "nomic-embed-text", 768);
    }

    public OllamaEmbedding(String baseUrl, String model, int dimension) {
        this.baseUrl = baseUrl;
        this.model = model;
        this.dimension = dimension;
        log.info("🧬 OllamaEmbedding 初始化: {}/api/embeddings, model={}, dim={}", baseUrl, model, dimension);
    }

    @Override
    public float[] embed(String text) {
        if (text == null || text.isBlank()) {
            return new float[dimension];
        }

        try {
            String requestBody = OBJECT_MAPPER.writeValueAsString(
                    java.util.Map.of("model", model, "prompt", text));

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/api/embeddings"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                    .timeout(Duration.ofSeconds(30))
                    .build();

            HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                log.warn("Ollama Embedding API 返回 {}", response.statusCode());
                return new float[dimension];
            }

            JsonNode root = OBJECT_MAPPER.readTree(response.body());
            JsonNode embeddingNode = root.get("embedding");

            if (embeddingNode == null || !embeddingNode.isArray()) {
                log.warn("Ollama Embedding 响应格式异常");
                return new float[dimension];
            }

            float[] result = new float[embeddingNode.size()];
            for (int i = 0; i < result.length; i++) {
                result[i] = embeddingNode.get(i).floatValue();
            }

            available = true;
            return result;

        } catch (Exception e) {
            log.warn("Ollama Embedding 调用失败: {}", e.getMessage());
            available = false;
            return new float[dimension];
        }
    }

    @Override
    public int getDimension() {
        return dimension;
    }

    @Override
    public String getProviderName() {
        return "ollama:" + model;
    }

    @Override
    public boolean isAvailable() {
        if (available != null) return available;
        // 首次检查
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/api/tags"))
                    .GET()
                    .timeout(Duration.ofSeconds(3))
                    .build();
            HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
            available = response.statusCode() == 200;
        } catch (Exception e) {
            available = false;
        }
        return available;
    }
}
