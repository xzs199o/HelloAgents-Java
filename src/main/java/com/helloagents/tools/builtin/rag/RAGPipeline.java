package com.helloagents.tools.builtin.rag;

import com.helloagents.core.llm.HelloAgentsLLM;
import com.helloagents.core.llm.LLMResponse;
import com.helloagents.memory.storage.QdrantVectorStore;
import com.helloagents.memory.storage.VectorStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * RAG 管道 — 协调文档转换、分块、嵌入、存储、检索全流程。
 * <p>
 * 核心架构 "五层七步" 设计模式：
 * <pre>
 * 用户层：RAGTool (统一接口)
 *   ↓
 * 应用层：智能问答、搜索、管理
 *   ↓
 * 处理层：文档解析 → Markdown → 分块 → 向量化
 *   ↓
 * 存储层：Qdrant / 内存向量存储
 *   ↓
 * 基础层：嵌入模型、LLM、数据库
 * </pre>
 * 处理流程：
 * <pre>
 * 任意格式文档 → DocumentConverter → Markdown → MarkdownChunker → 分块
 * → TextEmbedder 向量化 → VectorStore 存储 → QueryExpander 扩展检索
 * </pre>
 */
public class RAGPipeline {

    private static final Logger log = LoggerFactory.getLogger(RAGPipeline.class);
    private static final DateTimeFormatter ID_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    private final DocumentConverter documentConverter;
    private final MarkdownChunker chunker;
    private final TextEmbedder embedder;
    private final QueryExpander queryExpander;
    private final VectorStore vectorStore;
    private final String ragNamespace;
    private final String userId;
    private final int defaultTopK;
    private final double defaultScoreThreshold;

    private int totalDocumentsIndexed = 0;
    private int totalChunksIndexed = 0;

    public RAGPipeline(String qdrantUrl, String qdrantApiKey,
                       String collectionName, String ragNamespace) {
        this(new DocumentConverter(), new MarkdownChunker(), new TextEmbedder(),
                new QueryExpander(),
                createVectorStore(qdrantUrl, qdrantApiKey, collectionName),
                ragNamespace, "default", 8, 0.0);
    }

    public RAGPipeline(String qdrantUrl, String qdrantApiKey,
                       String collectionName, String ragNamespace, String userId) {
        this(new DocumentConverter(), new MarkdownChunker(), new TextEmbedder(),
                new QueryExpander(),
                createVectorStore(qdrantUrl, qdrantApiKey, collectionName),
                ragNamespace, userId, 8, 0.0);
    }

    public RAGPipeline(DocumentConverter documentConverter, MarkdownChunker chunker,
                       TextEmbedder embedder, QueryExpander queryExpander,
                       VectorStore vectorStore, String ragNamespace, String userId,
                       int defaultTopK, double defaultScoreThreshold) {
        this.documentConverter = documentConverter;
        this.chunker = chunker;
        this.embedder = embedder;
        this.queryExpander = queryExpander;
        this.vectorStore = vectorStore;
        this.ragNamespace = ragNamespace;
        this.userId = userId != null ? userId : "default";
        this.defaultTopK = defaultTopK;
        this.defaultScoreThreshold = defaultScoreThreshold;
        this.vectorStore.ensureCollection();
    }

    // ==================== 索引 ====================

    public int indexDocument(String filePath) {
        if (filePath == null || filePath.isBlank()) return 0;
        log.info("[RAG] 开始索引文档: {}", filePath);
        String markdown = documentConverter.convertToMarkdown(filePath);
        if (markdown.isBlank()) return 0;
        List<MarkdownChunker.Chunk> chunks = chunker.chunkWithSource(markdown, filePath);
        if (chunks.isEmpty()) return 0;
        indexChunks(chunks);
        totalDocumentsIndexed++;
        return chunks.size();
    }

    public Map<String, Integer> indexDocuments(List<String> filePaths) {
        Map<String, Integer> results = new LinkedHashMap<>();
        for (String path : filePaths) results.put(path, indexDocument(path));
        return results;
    }

    public int indexMarkdown(String markdown, String source) {
        if (markdown == null || markdown.isBlank()) return 0;
        List<MarkdownChunker.Chunk> chunks = chunker.chunkWithSource(markdown, source);
        if (chunks.isEmpty()) return 0;
        indexChunks(chunks);
        totalDocumentsIndexed++;
        return chunks.size();
    }

    private void indexChunks(List<MarkdownChunker.Chunk> chunks) {
        int batchSize = 64;
        List<VectorStore.VectorRecord> records = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            MarkdownChunker.Chunk chunk = chunks.get(i);
            String chunkId = generateChunkId(chunk.getSource(), i);
            String processedContent = TextEmbedder.preprocessForEmbedding(chunk.getContent());
            float[] vector = embedder.embed(processedContent);
            Map<String, Object> payload = buildChunkPayload(chunk, chunkId);
            records.add(new VectorStore.VectorRecord(chunkId, vector, payload));
            if (records.size() >= batchSize) { vectorStore.upsertBatch(records); records.clear(); }
        }
        if (!records.isEmpty()) vectorStore.upsertBatch(records);
        totalChunksIndexed += chunks.size();
    }

    // ==================== 检索 ====================

    public List<SearchResult> search(String query, int topK) {
        return search(query, topK, false, 0, false);
    }

    public List<SearchResult> search(String query, int topK,
                                      boolean enableMqe, int mqeExpansions,
                                      boolean enableHyde) {
        if (query == null || query.isBlank()) return List.of();

        List<String> expandedQueries;
        if (enableMqe || enableHyde) {
            expandedQueries = queryExpander.buildExpandedQueries(query, topK, enableMqe, mqeExpansions, enableHyde);
        } else {
            expandedQueries = List.of(query);
        }

        int poolSize = Math.max(topK * 4, 20);
        int perQuery = Math.max(1, poolSize / Math.max(1, expandedQueries.size()));

        Map<String, Object> filter = new LinkedHashMap<>();
        filter.put("memory_type", "rag_chunk");
        filter.put("is_rag_data", true);
        filter.put("data_source", "rag_pipeline");
        filter.put("rag_namespace", ragNamespace);
        filter.put("user_id", userId);

        Map<String, SearchResult> aggregated = new LinkedHashMap<>();
        for (String eq : expandedQueries) {
            float[] queryVector = embedder.embed(eq);
            List<VectorStore.ScoredVector> hits = vectorStore.search(queryVector, perQuery, filter);
            for (VectorStore.ScoredVector hit : hits) {
                SearchResult existing = aggregated.get(hit.id());
                if (existing == null || hit.score() > existing.getScore()) {
                    aggregated.put(hit.id(), new SearchResult(hit.id(), hit.score(), hit.payload()));
                }
            }
        }

        List<SearchResult> results = new ArrayList<>(aggregated.values());
        results.sort((a, b) -> Float.compare(b.getScore(), a.getScore()));
        List<SearchResult> topResults = results.subList(0, Math.min(results.size(), topK));
        log.info("[RAG] 检索完成: query='{}', expanded={}, results={} → top{}",
                query, expandedQueries.size(), results.size(), topK);
        return topResults;
    }

    // ==================== LLM 增强问答 ====================

    public String queryWithLlm(String query, int topK) {
        return queryWithLlm(query, topK, false, 2, false);
    }

    public String queryWithLlm(String query, int topK,
                                boolean enableMqe, int mqeExpansions,
                                boolean enableHyde) {
        List<SearchResult> context = search(query, topK, enableMqe, mqeExpansions, enableHyde);
        if (context.isEmpty()) return "未找到与问题相关的文档。";

        StringBuilder contextBuilder = new StringBuilder();
        for (int i = 0; i < context.size(); i++) {
            SearchResult r = context.get(i);
            String content = (String) r.getPayload().getOrDefault("content", "");
            String heading = (String) r.getPayload().getOrDefault("heading_path", "");
            contextBuilder.append("[").append(i + 1).append("] ");
            if (!heading.isBlank()) contextBuilder.append("(").append(heading).append(") ");
            contextBuilder.append(content).append("\n\n");
        }

        try {
            HelloAgentsLLM llm = HelloAgentsLLM.fromEnv();
            List<Map<String, Object>> messages = new ArrayList<>();
            messages.add(Map.of("role", "system", "content",
                    "你是一个知识库问答助手。根据提供的上下文信息，回答用户的问题。"
                    + "如果上下文不足以回答问题，请如实说明。引用上下文中的内容时注明来源编号。"));
            messages.add(Map.of("role", "user", "content",
                    "【上下文信息】\n" + contextBuilder + "\n\n【用户问题】\n" + query));
            LLMResponse response = llm.invoke(messages);
            return response.getContent() != null ? response.getContent() : "无法生成答案。";
        } catch (Exception e) {
            log.warn("[RAG] LLM 问答失败: {}", e.getMessage());
            StringBuilder fallback = new StringBuilder("📚 找到 " + context.size() + " 条相关文档:\n\n");
            for (int i = 0; i < context.size(); i++) {
                fallback.append(i + 1).append(". ")
                        .append(context.get(i).getContentPreview(100)).append("\n");
            }
            return fallback.toString().trim();
        }
    }

    // ==================== 管理 ====================

    public Map<String, Object> getStats() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total_documents", totalDocumentsIndexed);
        result.put("total_chunks", totalChunksIndexed);
        result.put("namespace", ragNamespace);
        result.put("vector_collection", vectorStore.getCollectionName());
        result.put("embedding_provider", embedder.getProviderName());
        result.put("embedding_dimension", embedder.getDimension());
        return result;
    }

    public boolean deleteDocument(String chunkId) { return vectorStore.delete(chunkId); }
    public VectorStore getVectorStore() { return vectorStore; }
    public TextEmbedder getEmbedder() { return embedder; }
    public QueryExpander getQueryExpander() { return queryExpander; }
    public String getUserId() { return userId; }

    // ==================== 工具方法 ====================

    private String generateChunkId(String source, int index) {
        String ts = LocalDateTime.now().format(ID_FORMATTER);
        String hash = Integer.toHexString((source != null ? source : "unknown").hashCode());
        return "rag_" + ts + "_" + hash + "_" + index;
    }

    private Map<String, Object> buildChunkPayload(MarkdownChunker.Chunk chunk, String chunkId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("memory_type", "rag_chunk");
        payload.put("is_rag_data", true);
        payload.put("data_source", "rag_pipeline");
        payload.put("rag_namespace", ragNamespace);
        payload.put("user_id", userId);
        payload.put("content", chunk.getContent());
        payload.put("chunk_id", chunkId);
        if (chunk.getHeadingPath() != null) payload.put("heading_path", chunk.getHeadingPath());
        if (chunk.getSource() != null) payload.put("source", chunk.getSource());
        payload.put("char_start", chunk.getStart());
        payload.put("char_end", chunk.getEnd());
        payload.put("indexed_at", LocalDateTime.now().toString());
        return payload;
    }

    private static VectorStore createVectorStore(String qdrantUrl, String qdrantApiKey, String collectionName) {
        int dimension = TextEmbedder.DEFAULT_DIMENSION;
        if (qdrantUrl != null && !qdrantUrl.isBlank()) {
            return new QdrantVectorStore(qdrantUrl,
                    collectionName != null ? collectionName : "rag_knowledge_base",
                    dimension, qdrantApiKey != null ? qdrantApiKey : "");
        }
        log.warn("[RAG] 未配置 Qdrant，使用内存向量存储（重启后数据丢失）");
        return new InMemoryVectorStore(dimension);
    }

    // ==================== 检索结果 ====================

    public static class SearchResult {
        private final String id;
        private final float score;
        private final Map<String, Object> payload;

        public SearchResult(String id, float score, Map<String, Object> payload) {
            this.id = id; this.score = score; this.payload = payload;
        }
        public String getId() { return id; }
        public float getScore() { return score; }
        public Map<String, Object> getPayload() { return payload; }

        public String getContentPreview(int maxLen) {
            String content = payload != null ? String.valueOf(payload.getOrDefault("content", "")) : "";
            String oneLine = content.replace('\n', ' ');
            return oneLine.length() <= maxLen ? oneLine : oneLine.substring(0, maxLen) + "...";
        }
        @Override public String toString() {
            return "SearchResult{id=" + id + ", score=" + String.format("%.4f", score) + "}";
        }
    }

    // ==================== 内存向量存储（兜底） ====================

    static class InMemoryVectorStore implements VectorStore {
        private final int dimension;
        private final Map<String, Record> store = new LinkedHashMap<>();
        record Record(float[] vector, Map<String, Object> payload) {}

        InMemoryVectorStore(int dimension) { this.dimension = dimension; }

        @Override public void ensureCollection() { log.info("[RAG] 内存向量存储已就绪 (dim={})", dimension); }
        @Override public void upsert(String id, float[] vector, Map<String, Object> payload) {
            store.put(id, new Record(vector, payload));
        }
        @Override public void upsertBatch(List<VectorRecord> records) {
            for (VectorRecord r : records) store.put(r.id(), new Record(r.vector(), r.payload()));
        }
        @Override public List<ScoredVector> search(float[] queryVector, int limit, Map<String, Object> filter) {
            List<ScoredVector> results = new ArrayList<>();
            for (Map.Entry<String, Record> entry : store.entrySet()) {
                Record record = entry.getValue();
                if (filter != null && !filter.isEmpty()) {
                    boolean match = true;
                    for (Map.Entry<String, Object> f : filter.entrySet()) {
                        if (!f.getValue().equals(record.payload().get(f.getKey()))) { match = false; break; }
                    }
                    if (!match) continue;
                }
                float score = cosineSimilarity(queryVector, record.vector());
                results.add(new ScoredVector(entry.getKey(), score, record.payload()));
            }
            results.sort((a, b) -> Float.compare(b.score(), a.score()));
            return results.subList(0, Math.min(results.size(), limit));
        }
        @Override public boolean delete(String id) { return store.remove(id) != null; }
        @Override public String getCollectionName() { return "in_memory_store"; }

        private float cosineSimilarity(float[] a, float[] b) {
            double dot = 0, normA = 0, normB = 0;
            int len = Math.min(a.length, b.length);
            for (int i = 0; i < len; i++) { dot += a[i] * b[i]; normA += a[i] * a[i]; normB += b[i] * b[i]; }
            double denom = Math.sqrt(normA) * Math.sqrt(normB);
            return denom > 0 ? (float) (dot / denom) : 0f;
        }
    }
}
