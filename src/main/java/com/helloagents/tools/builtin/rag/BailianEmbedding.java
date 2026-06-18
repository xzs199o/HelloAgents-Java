package com.helloagents.tools.builtin.rag;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.helloagents.memory.embedding.EmbeddingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 百炼（DashScope）文本嵌入服务 — 调用阿里云百炼 API。
 * <p>
 * API: POST https://dashscope.aliyuncs.com/api/v1/services/embeddings/text-embedding/text-embedding
 * 模型: text-embedding-v3（1024 维）
 * 需要环境变量 DASHSCOPE_API_KEY。
 */
public class BailianEmbedding implements EmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(BailianEmbedding.class);

    private static final String DEFAULT_API_URL =
            "https://dashscope.aliyuncs.com/api/v1/services/embeddings/text-embedding/text-embedding";
    private static final String DEFAULT_MODEL = "text-embedding-v3";
    private static final int DEFAULT_DIMENSION = 1024;

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10)).build();

    private final String apiKey;
    private final String model;
    private final int dimension;
    private final String apiUrl;
    private volatile Boolean available;

    public BailianEmbedding(String apiKey) {
        this(apiKey, DEFAULT_MODEL, DEFAULT_DIMENSION, DEFAULT_API_URL);
    }

    public BailianEmbedding(String apiKey, String model, int dimension, String apiUrl) {
        this.apiKey = apiKey;
        this.model = model;
        this.dimension = dimension;
        this.apiUrl = apiUrl;
    }

    @Override
    public float[] embed(String text) {
        if (text == null || text.isBlank()) return new float[dimension];
        List<float[]> results = embedBatch(List.of(text));
        return results.isEmpty() ? new float[dimension] : results.getFirst();
    }

    public List<float[]> embedBatch(List<String> texts) {
        List<float[]> results = new ArrayList<>();
        try {
            ObjectNode body = OBJECT_MAPPER.createObjectNode();
            body.put("model", model);
            ObjectNode input = body.putObject("input");
            ArrayNode textsArr = input.putArray("texts");
            for (String t : texts) textsArr.add(t != null ? t : "");

            ObjectNode params = body.putObject("parameters");
            params.put("text_type", "document");

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(apiUrl))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(OBJECT_MAPPER.writeValueAsString(body)))
                    .timeout(Duration.ofSeconds(60))
                    .build();

            HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                log.warn("[RAG] 百炼 API 返回 {}: {}", response.statusCode(), response.body());
                available = false;
                return results;
            }

            JsonNode root = OBJECT_MAPPER.readTree(response.body());
            JsonNode output = root.get("output");
            if (output == null) return results;

            JsonNode embeddings = output.get("embeddings");
            if (embeddings != null && embeddings.isArray()) {
                for (JsonNode emb : embeddings) {
                    JsonNode vector = emb.get("embedding");
                    if (vector != null && vector.isArray()) {
                        float[] vec = new float[vector.size()];
                        for (int i = 0; i < vec.length; i++) vec[i] = vector.get(i).floatValue();
                        results.add(vec);
                    }
                }
            }
            available = true;
        } catch (Exception e) {
            log.warn("[RAG] 百炼 API 调用失败: {}", e.getMessage());
            available = false;
        }
        return results;
    }

    @Override public int getDimension() { return dimension; }
    @Override public String getProviderName() { return "bailian:" + model; }
    @Override public boolean isAvailable() {
        if (available != null) return available;
        available = apiKey != null && !apiKey.isBlank();
        return available;
    }
}
