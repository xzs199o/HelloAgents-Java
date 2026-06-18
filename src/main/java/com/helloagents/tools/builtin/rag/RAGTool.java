package com.helloagents.tools.builtin.rag;

import com.helloagents.tools.Tool;
import com.helloagents.tools.ToolErrorCode;
import com.helloagents.tools.ToolParameter;
import com.helloagents.tools.ToolResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.stream.Collectors;

/**
 * RAG 工具 — 智能体的统一知识库管理接口。
 * <p>
 * 对应 Python: {@code RAGTool}
 * <p>
 * 提供完整的 RAG 能力：
 * <ul>
 *   <li><b>add</b> — 添加多格式文档（PDF、Office、图片、代码等）</li>
 *   <li><b>search</b> — 智能检索与召回（支持 MQE/HyDE）</li>
 *   <li><b>query</b> — LLM 增强问答</li>
 *   <li><b>list</b> — 知识库统计信息</li>
 *   <li><b>delete</b> — 删除文档/分块</li>
 * </ul>
 * <p>
 * 核心流程：检索 → 注入 Prompt → 原流程生成
 */
public class RAGTool extends Tool {

    private static final Logger log = LoggerFactory.getLogger(RAGTool.class);

    private final RAGPipeline pipeline;

    public RAGTool(String qdrantUrl, String qdrantApiKey,
                   String collectionName, String ragNamespace) {
        this(qdrantUrl, qdrantApiKey, collectionName, ragNamespace, "default");
    }

    public RAGTool(String qdrantUrl, String qdrantApiKey,
                   String collectionName, String ragNamespace, String userId) {
        super("rag",
                "RAG 知识库工具 — 支持添加多格式文档（PDF、Office、代码等）、智能检索、增强问答、知识库管理。"
                + "操作: add(添加文档), search(语义搜索), query(增强问答), list(统计), delete(删除)。"
                + "支持 MQE 多查询扩展和 HyDE 假设文档嵌入。",
                false);
        this.pipeline = new RAGPipeline(qdrantUrl, qdrantApiKey, collectionName, ragNamespace, userId);
    }

    public RAGTool(RAGPipeline pipeline) {
        super("rag",
                "RAG 知识库工具 — 支持添加多格式文档、智能检索、增强问答、知识库管理。"
                + "操作: add, search, query, list, delete。",
                false);
        this.pipeline = pipeline;
    }

    @Override
    public List<ToolParameter> getParameters() {
        return List.of(
                new ToolParameter("action", "string",
                        "要执行的操作: add(添加文档), search(语义搜索), query(增强问答), list(统计), delete(删除)", true),
                new ToolParameter("file_path", "string", "文件路径（add 操作需要，支持 PDF、Office、代码、图片等）", false),
                new ToolParameter("content", "string", "文本内容（add 操作可直接传入文本，替代 file_path）", false),
                new ToolParameter("source", "string", "文档来源描述（add 操作可选）", false),
                new ToolParameter("query", "string", "搜索查询（search/query 操作需要）", false),
                new ToolParameter("top_k", "integer", "返回数量上限（默认 8）", false),
                new ToolParameter("enable_mqe", "boolean", "是否启用多查询扩展 MQE（默认 false）", false),
                new ToolParameter("mqe_expansions", "integer", "MQE 扩展数量（默认 2）", false),
                new ToolParameter("enable_hyde", "boolean", "是否启用假设文档嵌入 HyDE（默认 false）", false),
                new ToolParameter("chunk_id", "string", "分块 ID（delete 操作需要）", false)
        );
    }

    @Override
    public ToolResponse run(Map<String, Object> parameters) {
        String action = parameters.containsKey("action")
                ? String.valueOf(parameters.get("action")).strip().toLowerCase() : "";
        if (action.isBlank()) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM,
                    "缺少必要参数: action，支持: add, search, query, list, delete");
        }
        try {
            return switch (action) {
                case "add" -> handleAdd(parameters);
                case "search" -> handleSearch(parameters);
                case "query" -> handleQuery(parameters);
                case "list" -> handleList();
                case "delete" -> handleDelete(parameters);
                default -> ToolResponse.error(ToolErrorCode.INVALID_PARAM,
                        "不支持的操作: " + action + "，支持: add, search, query, list, delete");
            };
        } catch (Exception e) {
            log.error("[RAG] 操作执行失败: action={}, error={}", action, e.getMessage(), e);
            return ToolResponse.error(ToolErrorCode.EXECUTION_ERROR, "❌ 执行 RAG 操作失败: " + e.getMessage());
        }
    }

    private ToolResponse handleAdd(Map<String, Object> params) {
        String filePath = String.valueOf(params.getOrDefault("file_path", ""));
        String content = String.valueOf(params.getOrDefault("content", ""));
        String source = String.valueOf(params.getOrDefault("source", ""));
        if (filePath.isBlank() && content.isBlank()) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "添加文档失败: 需要提供 file_path 或 content");
        }
        int chunkCount;
        if (!filePath.isBlank()) {
            if (source.isBlank()) source = filePath;
            chunkCount = pipeline.indexDocument(filePath);
            if (chunkCount == 0) {
                return ToolResponse.error(ToolErrorCode.EXECUTION_ERROR, "❌ 文档转换失败或不支持: " + filePath);
            }
            return ToolResponse.success("✅ 文档已添加到知识库: " + filePath + "\n   - 生成 " + chunkCount + " 个分块");
        }
        if (source.isBlank()) source = "inline_text_" + System.currentTimeMillis();
        chunkCount = pipeline.indexMarkdown(content, source);
        return ToolResponse.success("✅ 文本已添加到知识库\n   - 生成 " + chunkCount + " 个分块");
    }

    @SuppressWarnings("unchecked")
    private ToolResponse handleSearch(Map<String, Object> params) {
        String query = String.valueOf(params.getOrDefault("query", ""));
        if (query.isBlank()) return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "搜索失败: query 不能为空");

        int topK = parseIntParam(params, "top_k", 8);
        boolean enableMqe = parseBooleanParam(params, "enable_mqe", false);
        int mqeExpansions = parseIntParam(params, "mqe_expansions", 2);
        boolean enableHyde = parseBooleanParam(params, "enable_hyde", false);

        List<RAGPipeline.SearchResult> results = pipeline.search(query, topK, enableMqe, mqeExpansions, enableHyde);
        if (results.isEmpty()) return ToolResponse.success("🔍 未找到与 '" + query + "' 相关的文档");

        StringBuilder sb = new StringBuilder("🔍 找到 ").append(results.size()).append(" 条相关结果:\n\n");
        for (int i = 0; i < results.size(); i++) {
            RAGPipeline.SearchResult r = results.get(i);
            String heading = r.getPayload() != null ? String.valueOf(r.getPayload().getOrDefault("heading_path", "")) : "";
            String source = r.getPayload() != null ? String.valueOf(r.getPayload().getOrDefault("source", "")) : "";
            sb.append(i + 1).append(". ");
            if (!heading.isBlank()) sb.append("[").append(heading).append("] ");
            sb.append(r.getContentPreview(150)).append("\n");
            sb.append("   📊 相似度: ").append(String.format("%.4f", r.getScore()));
            if (!source.isBlank()) sb.append(" | 📁 ").append(source);
            sb.append("\n\n");
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("query", query);
        data.put("total_results", results.size());
        data.put("results", results.stream().map(r -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", r.getId());
            item.put("score", r.getScore());
            item.put("preview", r.getContentPreview(200));
            if (r.getPayload() != null) {
                item.put("heading_path", r.getPayload().getOrDefault("heading_path", ""));
                item.put("source", r.getPayload().getOrDefault("source", ""));
            }
            return item;
        }).collect(Collectors.toList()));

        return ToolResponse.success(sb.toString().trim(), data);
    }

    private ToolResponse handleQuery(Map<String, Object> params) {
        String query = String.valueOf(params.getOrDefault("query", ""));
        if (query.isBlank()) return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "问答失败: query 不能为空");

        int topK = parseIntParam(params, "top_k", 8);
        boolean enableMqe = parseBooleanParam(params, "enable_mqe", false);
        int mqeExpansions = parseIntParam(params, "mqe_expansions", 2);
        boolean enableHyde = parseBooleanParam(params, "enable_hyde", false);

        String answer = pipeline.queryWithLlm(query, topK, enableMqe, mqeExpansions, enableHyde);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("query", query);
        data.put("answer", answer);
        return ToolResponse.success("💡 Q: " + query + "\n\n" + answer, data);
    }

    private ToolResponse handleList() {
        Map<String, Object> stats = pipeline.getStats();
        StringBuilder sb = new StringBuilder("📊 RAG 知识库统计\n").append("=".repeat(30)).append("\n");
        sb.append("📁 文档数: ").append(stats.get("total_documents")).append("\n");
        sb.append("🧩 分块数: ").append(stats.get("total_chunks")).append("\n");
        sb.append("🏷️  命名空间: ").append(stats.get("namespace")).append("\n");
        sb.append("🗄️  向量集合: ").append(stats.get("vector_collection")).append("\n");
        sb.append("🧬 嵌入模型: ").append(stats.get("embedding_provider")).append("\n");
        sb.append("📐 向量维度: ").append(stats.get("embedding_dimension")).append("\n");
        return ToolResponse.success(sb.toString().trim(), stats);
    }

    private ToolResponse handleDelete(Map<String, Object> params) {
        String chunkId = String.valueOf(params.getOrDefault("chunk_id", ""));
        if (chunkId.isBlank()) return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "删除失败: chunk_id 不能为空");
        boolean deleted = pipeline.deleteDocument(chunkId);
        return deleted ? ToolResponse.success("✅ 已删除分块: " + chunkId)
                : ToolResponse.error(ToolErrorCode.EXECUTION_ERROR, "❌ 删除失败，未找到: " + chunkId);
    }

    public RAGPipeline getPipeline() { return pipeline; }

    private int parseIntParam(Map<String, Object> params, String key, int defaultValue) {
        if (!params.containsKey(key)) return defaultValue;
        Object val = params.get(key);
        if (val instanceof Number n) return n.intValue();
        try { return Integer.parseInt(String.valueOf(val)); } catch (NumberFormatException e) { return defaultValue; }
    }

    private boolean parseBooleanParam(Map<String, Object> params, String key, boolean defaultValue) {
        if (!params.containsKey(key)) return defaultValue;
        Object val = params.get(key);
        if (val instanceof Boolean b) return b;
        return "true".equals(String.valueOf(val).strip().toLowerCase());
    }
}
