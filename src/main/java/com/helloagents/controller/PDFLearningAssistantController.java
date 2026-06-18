package com.helloagents.controller;

import com.helloagents.tools.builtin.MemoryTool;
import com.helloagents.tools.builtin.pdfassistant.PDFLearningAssistant;
import com.helloagents.tools.builtin.rag.RAGTool;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * PDF 学习助手 REST API 控制器。
 * <p>
 * 提供 HTTP 接口，供前端 Web 应用调用。
 * <p>
 * 对应 Python Gradio 版本（第 8.4 节）的前端交互层。
 *
 * <pre>
 * API 端点：
 *   POST /api/assistant/load    — 加载 PDF 文档
 *   POST /api/assistant/ask     — 向文档提问
 *   POST /api/assistant/note    — 添加学习笔记
 *   POST /api/assistant/recall  — 回顾学习历程
 *   GET  /api/assistant/stats   — 获取学习统计
 *   POST /api/assistant/report  — 生成学习报告
 *   GET  /api/assistant/info    — 获取会话信息
 * </pre>
 */
@RestController
@RequestMapping("/api/assistant")
public class PDFLearningAssistantController {

    private final PDFLearningAssistant assistant;

    @Autowired
    public PDFLearningAssistantController(MemoryTool memoryTool, RAGTool ragTool) {
        this.assistant = new PDFLearningAssistant("default_user", memoryTool, ragTool);
    }

    // ==================== 核心功能端点 ====================

    /**
     * 加载 PDF 文档。
     * <p>
     * 请求体: {"file_path": "/path/to/document.pdf"}
     */
    @PostMapping("/load")
    public ResponseEntity<Map<String, Object>> loadDocument(@RequestBody Map<String, String> request) {
        String filePath = request.getOrDefault("file_path", "");
        if (filePath.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "file_path 不能为空"
            ));
        }

        Map<String, Object> result = assistant.loadDocument(filePath);
        if (Boolean.TRUE.equals(result.get("success"))) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.badRequest().body(result);
        }
    }

    /**
     * 向文档提问。
     * <p>
     * 请求体: {"question": "...", "use_advanced_search": true}
     */
    @PostMapping("/ask")
    public ResponseEntity<Map<String, Object>> ask(@RequestBody Map<String, Object> request) {
        String question = request.containsKey("question")
                ? String.valueOf(request.get("question")) : "";
        if (question.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "question 不能为空"
            ));
        }

        boolean useAdvancedSearch = request.containsKey("use_advanced_search")
                ? Boolean.parseBoolean(String.valueOf(request.get("use_advanced_search")))
                : true;

        String answer = assistant.ask(question, useAdvancedSearch);

        return ResponseEntity.ok(Map.of(
                "success", true,
                "question", question,
                "answer", answer
        ));
    }

    /**
     * 添加学习笔记。
     * <p>
     * 请求体: {"content": "...", "concept": "LLM"}
     */
    @PostMapping("/note")
    public ResponseEntity<Map<String, Object>> addNote(@RequestBody Map<String, String> request) {
        String content = request.getOrDefault("content", "");
        if (content.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "content 不能为空"
            ));
        }

        String concept = request.get("concept");
        assistant.addNote(content, concept);

        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "✅ 笔记已保存到语义记忆"
        ));
    }

    /**
     * 回顾学习历程。
     * <p>
     * 请求体: {"query": "...", "limit": 5}
     */
    @PostMapping("/recall")
    public ResponseEntity<Map<String, Object>> recall(@RequestBody Map<String, Object> request) {
        String query = request.containsKey("query")
                ? String.valueOf(request.get("query")) : "";
        if (query.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "query 不能为空"
            ));
        }

        int limit = request.containsKey("limit")
                ? Integer.parseInt(String.valueOf(request.get("limit")))
                : 5;

        String result = assistant.recall(query, limit);

        return ResponseEntity.ok(Map.of(
                "success", true,
                "query", query,
                "result", result
        ));
    }

    /**
     * 获取学习统计信息。
     */
    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getStats() {
        Map<String, Object> stats = assistant.getStats();
        return ResponseEntity.ok(Map.of(
                "success", true,
                "stats", stats
        ));
    }

    /**
     * 生成学习报告。
     * <p>
     * 请求体: {"save_to_file": true}
     */
    @PostMapping("/report")
    public ResponseEntity<Map<String, Object>> generateReport(@RequestBody Map<String, Object> request) {
        boolean saveToFile = request.containsKey("save_to_file")
                ? Boolean.parseBoolean(String.valueOf(request.get("save_to_file")))
                : true;

        Map<String, Object> report = assistant.generateReport(saveToFile);
        return ResponseEntity.ok(Map.of(
                "success", true,
                "report", report
        ));
    }

    /**
     * 获取助手基本信息。
     */
    @GetMapping("/info")
    public ResponseEntity<Map<String, Object>> getInfo() {
        return ResponseEntity.ok(Map.of(
                "success", true,
                "user_id", assistant.getUserId(),
                "session_id", assistant.getSessionId(),
                "current_document", assistant.getCurrentDocument() != null
                        ? assistant.getCurrentDocument() : "未加载"
        ));
    }
}
