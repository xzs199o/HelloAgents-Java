package com.helloagents.tools.builtin.pdfassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.helloagents.tools.ToolResponse;
import com.helloagents.tools.builtin.MemoryTool;
import com.helloagents.tools.builtin.rag.RAGTool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 智能文档问答助手 — 封装 RAGTool 和 MemoryTool 的调用逻辑。
 * <p>
 * 对应 Python: {@code class PDFLearningAssistant}（第 8.4.2 节）
 * <p>
 * 核心功能：
 * <ul>
 *   <li>{@link #loadDocument(String)} — 加载 PDF 文档到知识库</li>
 *   <li>{@link #ask(String, boolean)} — 向文档提问（支持 MQE + HyDE 高级检索）</li>
 *   <li>{@link #addNote(String, String)} — 添加学习笔记</li>
 *   <li>{@link #recall(String, int)} — 回顾学习历程</li>
 *   <li>{@link #getStats()} — 获取学习统计</li>
 *   <li>{@link #generateReport(boolean)} — 生成学习报告</li>
 * </ul>
 *
 * <pre>
 * 使用示例:
 *   PDFLearningAssistant assistant = new PDFLearningAssistant("user1", memoryTool, ragTool);
 *   assistant.loadDocument("/path/to/doc.pdf");
 *   String answer = assistant.ask("什么是大语言模型？", true);
 *   assistant.addNote("LLM 是一种基于 Transformer 的语言模型", "LLM");
 *   String history = assistant.recall("大语言模型", 5);
 *   Map&lt;String, Object&gt; stats = assistant.getStats();
 *   Map&lt;String, Object&gt; report = assistant.generateReport(true);
 * </pre>
 */
public class PDFLearningAssistant {

    private static final Logger log = LoggerFactory.getLogger(PDFLearningAssistant.class);
    private static final DateTimeFormatter SESSION_FORMATTER =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule());

    /** 用户 ID */
    private final String userId;

    /** 当前会话 ID */
    private final String sessionId;

    /** 记忆工具 */
    private final MemoryTool memoryTool;

    /** RAG 知识库工具 */
    private final RAGTool ragTool;

    /** 学习统计 */
    private final LearningStats stats;

    /** 当前加载的文档名 */
    private String currentDocument;

    // ==================== 构造方法 ====================

    /**
     * 创建 PDF 学习助手。
     * <p>
     * 对应 Python: {@code PDFLearningAssistant.__init__(self, user_id)}
     *
     * @param userId     用户 ID，用于隔离不同用户的数据
     * @param memoryTool 记忆工具实例（由 Spring 注入或手动创建）
     * @param ragTool    RAG 知识库工具实例（由 Spring 注入或手动创建）
     */
    public PDFLearningAssistant(String userId, MemoryTool memoryTool, RAGTool ragTool) {
        this.userId = userId;
        this.sessionId = "session_" + LocalDateTime.now().format(SESSION_FORMATTER);
        this.memoryTool = memoryTool;
        this.ragTool = ragTool;
        this.stats = new LearningStats();
        this.currentDocument = null;
    }

    // ==================== 步骤 1: 加载文档 ====================

    /**
     * 加载 PDF 文档到知识库。
     * <p>
     * 对应 Python: {@code PDFLearningAssistant.load_document(self, pdf_path)}
     * <p>
     * 处理流程：
     * <ol>
     *   <li>验证文件存在</li>
     *   <li>调用 RAGTool 处理 PDF（MarkItDown 转换 → 智能分块 → 向量化）</li>
     *   <li>记录加载事件到情景记忆</li>
     * </ol>
     *
     * @param pdfPath PDF 文件路径
     * @return 包含 success 和 message 的结果 Map
     */
    public Map<String, Object> loadDocument(String pdfPath) {
        Map<String, Object> result = new LinkedHashMap<>();

        // 验证文件存在
        File file = new File(pdfPath);
        if (!file.exists() || !file.isFile()) {
            result.put("success", false);
            result.put("message", "文件不存在: " + pdfPath);
            return result;
        }

        long startTime = System.currentTimeMillis();

        // 【RAGTool】处理 PDF: MarkItDown 转换 → 智能分块 → 向量化
        ToolResponse ragResponse = ragTool.run(Map.of(
                "action", "add",
                "file_path", pdfPath
        ));

        long processTime = System.currentTimeMillis() - startTime;

        if (ragResponse.isSuccess()) {
            this.currentDocument = file.getName();
            stats.documentsLoaded++;

            // 【MemoryTool】记录加载事件到情景记忆
            memoryTool.run(Map.of(
                    "action", "add",
                    "content", "加载了文档《" + currentDocument + "》",
                    "memory_type", "episodic",
                    "importance", 0.9,
                    "event_type", "document_loaded",
                    "session_id", sessionId
            ));

            result.put("success", true);
            result.put("message", "✅ 加载成功！(耗时: " + String.format("%.1f", processTime / 1000.0) + "秒)");
            result.put("document", currentDocument);
            result.put("rag_response", ragResponse.getText());
        } else {
            result.put("success", false);
            result.put("message", "❌ 加载失败: " + ragResponse.getText());
        }

        return result;
    }

    // ==================== 步骤 2: 智能问答 ====================

    /**
     * 向文档提问。
     * <p>
     * 对应 Python: {@code PDFLearningAssistant.ask(self, question, use_advanced_search)}
     * <p>
     * 处理流程：
     * <ol>
     *   <li>记录问题到工作记忆</li>
     *   <li>调用 RAGTool 高级检索（MQE + HyDE）</li>
     *   <li>记录问答交互到情景记忆</li>
     * </ol>
     *
     * @param question           用户问题
     * @param useAdvancedSearch  是否使用高级检索（MQE 多查询扩展 + HyDE 假设文档嵌入）
     * @return 答案文本
     */
    public String ask(String question, boolean useAdvancedSearch) {
        if (currentDocument == null) {
            return "⚠️ 请先加载文档！";
        }

        // 【MemoryTool】记录问题到工作记忆
        memoryTool.run(Map.of(
                "action", "add",
                "content", "提问: " + question,
                "memory_type", "working",
                "importance", 0.6,
                "session_id", sessionId
        ));

        // 【RAGTool】使用高级检索获取答案
        ToolResponse ragResponse = ragTool.run(Map.of(
                "action", "query",
                "query", question,
                "top_k", 5,
                "enable_mqe", useAdvancedSearch,
                "enable_hyde", useAdvancedSearch
        ));

        // 【MemoryTool】记录问答交互到情景记忆
        memoryTool.run(Map.of(
                "action", "add",
                "content", "关于'" + question + "'的学习",
                "memory_type", "episodic",
                "importance", 0.7,
                "event_type", "qa_interaction",
                "session_id", sessionId
        ));

        stats.questionsAsked++;

        return ragResponse.getText();
    }

    // ==================== 步骤 3: 学习笔记 ====================

    /**
     * 添加学习笔记。
     * <p>
     * 对应 Python: {@code PDFLearningAssistant.add_note(self, content, concept)}
     * <p>
     * 将笔记保存到语义记忆（Semantic Memory），用于长期知识存储。
     *
     * @param content 笔记内容
     * @param concept 所属概念（可选），如 "LLM"、"Transformer"、"RAG"
     */
    public void addNote(String content, String concept) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("action", "add");
        params.put("content", content);
        params.put("memory_type", "semantic");
        params.put("importance", 0.8);
        params.put("concept", concept != null ? concept : "general");
        params.put("session_id", sessionId);

        memoryTool.run(params);
        stats.conceptsLearned++;
    }

    // ==================== 步骤 4: 记忆回顾 ====================

    /**
     * 回顾学习历程。
     * <p>
     * 对应 Python: {@code PDFLearningAssistant.recall(self, query, limit)}
     * <p>
     * 从记忆系统中检索相关学习记录（跨工作记忆、情景记忆、语义记忆）。
     *
     * @param query 搜索查询
     * @param limit 返回数量上限
     * @return 记忆检索结果文本
     */
    public String recall(String query, int limit) {
        ToolResponse response = memoryTool.run(Map.of(
                "action", "search",
                "query", query,
                "limit", limit
        ));
        return response.getText();
    }

    // ==================== 步骤 5: 统计与报告 ====================

    /**
     * 获取学习统计信息。
     * <p>
     * 对应 Python: {@code PDFLearningAssistant.get_stats(self)}
     *
     * @return 统计信息 Map
     */
    public Map<String, Object> getStats() {
        long durationSeconds = stats.getDurationSeconds();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("会话时长", durationSeconds + "秒");
        result.put("加载文档", stats.documentsLoaded);
        result.put("提问次数", stats.questionsAsked);
        result.put("学习笔记", stats.conceptsLearned);
        result.put("当前文档", currentDocument != null ? currentDocument : "未加载");
        result.put("会话ID", sessionId);
        return result;
    }

    /**
     * 生成学习报告。
     * <p>
     * 对应 Python: {@code PDFLearningAssistant.generate_report(self, save_to_file)}
     * <p>
     * 整合记忆摘要和 RAG 统计信息，生成完整的 JSON 学习报告。
     *
     * @param saveToFile 是否保存报告到 JSON 文件
     * @return 报告 Map（含 session_info, learning_metrics, memory_summary, rag_status）
     */
    public Map<String, Object> generateReport(boolean saveToFile) {
        // 获取记忆摘要
        ToolResponse memorySummary = memoryTool.run(Map.of("action", "summary"));

        // 获取 RAG 知识库统计
        ToolResponse ragStats = ragTool.run(Map.of("action", "list"));

        long durationSeconds = stats.getDurationSeconds();

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("session_info", Map.of(
                "session_id", sessionId,
                "user_id", userId,
                "start_time", stats.sessionStart.toString(),
                "duration_seconds", durationSeconds
        ));
        report.put("learning_metrics", Map.of(
                "documents_loaded", stats.documentsLoaded,
                "questions_asked", stats.questionsAsked,
                "concepts_learned", stats.conceptsLearned
        ));
        report.put("memory_summary", memorySummary.getText());
        report.put("rag_status", ragStats.getText());

        if (saveToFile) {
            String reportFile = "learning_report_" + sessionId + ".json";
            try {
                OBJECT_MAPPER.writerWithDefaultPrettyPrinter()
                        .writeValue(new File(reportFile), report);
                report.put("report_file", reportFile);
                log.info("📄 学习报告已保存: {}", reportFile);
            } catch (IOException e) {
                log.error("❌ 保存学习报告失败: {}", e.getMessage());
            }
        }

        return report;
    }

    // ==================== 辅助方法 ====================

    /**
     * 获取完整知识库统计（调用 RAGTool list 操作）。
     */
    public Map<String, Object> getRagStats() {
        ToolResponse response = ragTool.run(Map.of("action", "list"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("text", response.getText());
        result.put("data", response.getData());
        return result;
    }

    /**
     * 获取记忆系统统计。
     */
    public Map<String, Object> getMemoryStats() {
        ToolResponse response = memoryTool.run(Map.of("action", "stats"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("text", response.getText());
        return result;
    }

    // ==================== Getter ====================

    public String getUserId() { return userId; }
    public String getSessionId() { return sessionId; }
    public String getCurrentDocument() { return currentDocument; }

    // ==================== 内部类 ====================

    /**
     * 学习统计信息。
     */
    private static class LearningStats {
        final LocalDateTime sessionStart = LocalDateTime.now();
        int documentsLoaded = 0;
        int questionsAsked = 0;
        int conceptsLearned = 0;

        long getDurationSeconds() {
            return Duration.between(sessionStart, LocalDateTime.now()).getSeconds();
        }
    }
}
