package com.helloagents.memory.storage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;

/**
 * Qdrant 向量存储 — 通过 REST API 操作本地或云端 Qdrant。
 * <p>
 * 对应 Python: {@code hello_agents/memory/stores/qdrant_store.py QdrantVectorStore}
 * <p>
 * 使用 Qdrant 的 REST API（端口 6333），无需 gRPC 依赖。
 */
public class QdrantVectorStore implements VectorStore {

    private static final Logger log = LoggerFactory.getLogger(QdrantVectorStore.class);

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private final String baseUrl;
    private final String collectionName;
    private final int vectorSize;
    private final String apiKey;

    public QdrantVectorStore(String baseUrl, String collectionName, int vectorSize) {
        this(baseUrl, collectionName, vectorSize, "");
    }

    public QdrantVectorStore(String baseUrl, String collectionName, int vectorSize, String apiKey) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.collectionName = collectionName;
        this.vectorSize = vectorSize;
        this.apiKey = apiKey;
    }

    @Override
    public void ensureCollection() {
        try {
            // 检查集合是否存在
            HttpRequest checkReq = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/collections/" + collectionName))
                    .header("Content-Type", "application/json")
                    .GET()
                    .timeout(Duration.ofSeconds(5))
                    .build();

            HttpResponse<String> checkResp = HTTP_CLIENT.send(checkReq, HttpResponse.BodyHandlers.ofString());

            if (checkResp.statusCode() == 200) {
                log.info("📦 Qdrant 集合 '{}' 已存在", collectionName);
                return;
            }

            // 创建集合
            ObjectNode createBody = OBJECT_MAPPER.createObjectNode();
            ObjectNode vectors = createBody.putObject("vectors");
            vectors.put("size", vectorSize);
            vectors.put("distance", "Cosine");

            HttpRequest createReq = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/collections/" + collectionName))
                    .header("Content-Type", "application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString(OBJECT_MAPPER.writeValueAsString(createBody)))
                    .timeout(Duration.ofSeconds(10))
                    .build();

            HttpResponse<String> createResp = HTTP_CLIENT.send(createReq, HttpResponse.BodyHandlers.ofString());

            if (createResp.statusCode() == 200) {
                log.info("📦 Qdrant 集合 '{}' 创建成功 (size={}, distance=Cosine)", collectionName, vectorSize);
            } else {
                log.warn("📦 Qdrant 集合创建返回 {}: {}", createResp.statusCode(), createResp.body());
            }

        } catch (Exception e) {
            log.error("❌ Qdrant 集合操作失败: {}", e.getMessage());
        }
    }

    @Override
    public void upsert(String id, float[] vector, Map<String, Object> payload) {
        try {
            ObjectNode body = OBJECT_MAPPER.createObjectNode();
            ArrayNode points = body.putArray("points");
            ObjectNode point = points.addObject();
            point.put("id", id);

            ArrayNode vectorArr = point.putArray("vector");
            for (float v : vector) vectorArr.add(v);

            if (payload != null && !payload.isEmpty()) {
                ObjectNode payloadNode = point.putObject("payload");
                for (Map.Entry<String, Object> entry : payload.entrySet()) {
                    writePayloadValue(payloadNode, entry.getKey(), entry.getValue());
                }
            }

            String url = baseUrl + "/collections/" + collectionName + "/points";
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Content-Type", "application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString(OBJECT_MAPPER.writeValueAsString(body)))
                    .timeout(Duration.ofSeconds(10))
                    .build();

            HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());

        } catch (Exception e) {
            log.warn("Qdrant upsert 失败: {}", e.getMessage());
        }
    }

    @Override
    public void upsertBatch(List<VectorRecord> records) {
        if (records == null || records.isEmpty()) return;

        try {
            ObjectNode body = OBJECT_MAPPER.createObjectNode();
            ArrayNode points = body.putArray("points");

            for (VectorRecord record : records) {
                ObjectNode point = points.addObject();
                point.put("id", record.id());

                ArrayNode vectorArr = point.putArray("vector");
                for (float v : record.vector()) vectorArr.add(v);

                if (record.payload() != null && !record.payload().isEmpty()) {
                    ObjectNode payloadNode = point.putObject("payload");
                    for (Map.Entry<String, Object> entry : record.payload().entrySet()) {
                        writePayloadValue(payloadNode, entry.getKey(), entry.getValue());
                    }
                }
            }

            String url = baseUrl + "/collections/" + collectionName + "/points";
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Content-Type", "application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString(OBJECT_MAPPER.writeValueAsString(body)))
                    .timeout(Duration.ofSeconds(30))
                    .build();

            HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());

        } catch (Exception e) {
            log.warn("Qdrant batch upsert 失败: {}", e.getMessage());
        }
    }

    @Override
    public List<ScoredVector> search(float[] queryVector, int limit, Map<String, Object> filter) {
        List<ScoredVector> results = new ArrayList<>();

        try {
            ObjectNode body = OBJECT_MAPPER.createObjectNode();
            body.put("limit", limit);

            ArrayNode vectorArr = body.putArray("vector");
            for (float v : queryVector) vectorArr.add(v);

            if (filter != null && !filter.isEmpty()) {
                ObjectNode filterNode = body.putObject("filter");
                ObjectNode must = filterNode.putObject("must");
                for (Map.Entry<String, Object> entry : filter.entrySet()) {
                    ObjectNode match = must.putObject("key");
                    match.put("match", String.valueOf(entry.getValue()));
                    // Simplified - Qdrant filter syntax is more complex
                }
            }

            String url = baseUrl + "/collections/" + collectionName + "/points/search";
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(OBJECT_MAPPER.writeValueAsString(body)))
                    .timeout(Duration.ofSeconds(10))
                    .build();

            HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 200) {
                JsonNode root = OBJECT_MAPPER.readTree(response.body());
                JsonNode resultArr = root.get("result");
                if (resultArr != null && resultArr.isArray()) {
                    for (JsonNode hit : resultArr) {
                        String hitId = hit.get("id").asText();
                        float score = hit.get("score").floatValue();

                        Map<String, Object> hitPayload = new LinkedHashMap<>();
                        JsonNode payloadNode = hit.get("payload");
                        if (payloadNode != null) {
                            payloadNode.fieldNames().forEachRemaining(key ->
                                    hitPayload.put(key, payloadNode.get(key).asText()));
                        }

                        results.add(new ScoredVector(hitId, score, hitPayload));
                    }
                }
            }

        } catch (Exception e) {
            log.warn("Qdrant search 失败: {}", e.getMessage());
        }

        results.sort((a, b) -> Float.compare(b.score(), a.score()));
        return results;
    }

    @Override
    public boolean delete(String id) {
        try {
            ObjectNode body = OBJECT_MAPPER.createObjectNode();
            ArrayNode points = body.putArray("points");
            points.add(id);

            String url = baseUrl + "/collections/" + collectionName + "/points/delete";
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(OBJECT_MAPPER.writeValueAsString(body)))
                    .timeout(Duration.ofSeconds(10))
                    .build();

            HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
            return response.statusCode() == 200;

        } catch (Exception e) {
            log.warn("Qdrant delete 失败: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public String getCollectionName() {
        return collectionName;
    }

    private void writePayloadValue(ObjectNode node, String key, Object value) {
        if (value instanceof String) node.put(key, (String) value);
        else if (value instanceof Number) node.put(key, ((Number) value).doubleValue());
        else if (value instanceof Boolean) node.put(key, (Boolean) value);
        else node.put(key, String.valueOf(value));
    }
}
