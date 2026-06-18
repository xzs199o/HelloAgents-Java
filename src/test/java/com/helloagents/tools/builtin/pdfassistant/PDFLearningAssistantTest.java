package com.helloagents.tools.builtin.pdfassistant;

import com.helloagents.tools.builtin.MemoryTool;
import com.helloagents.tools.builtin.rag.RAGTool;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * PDFLearningAssistant 单元测试。
 * <p>
 * 使用内存回退模式的 RAGTool 和 MemoryTool，
 * 验证核心业务逻辑的正确性，不依赖外部基础设施。
 */
class PDFLearningAssistantTest {

    private PDFLearningAssistant assistant;

    @BeforeEach
    void setUp() {
        // 使用内存回退的 RAGTool（不存在的 Qdrant 地址会触发框架的 InMemory 回退）
        RAGTool ragTool = new RAGTool("http://localhost:16333", "",
                "test_collection", "test_namespace");
        MemoryTool memoryTool = new MemoryTool();

        assistant = new PDFLearningAssistant("test_user", memoryTool, ragTool);
    }

    @Test
    @DisplayName("初始化应设置正确的用户 ID 和会话 ID")
    void testInitialization() {
        assertEquals("test_user", assistant.getUserId());
        assertNotNull(assistant.getSessionId());
        assertTrue(assistant.getSessionId().startsWith("session_"));
        assertNull(assistant.getCurrentDocument());
    }

    @Test
    @DisplayName("加载不存在的文件应返回错误")
    void testLoadNonExistentFile() {
        Map<String, Object> result = assistant.loadDocument("/tmp/nonexistent_file_xyz.pdf");
        assertFalse((Boolean) result.get("success"));
        assertTrue(((String) result.get("message")).contains("不存在"));
    }

    @Test
    @DisplayName("未加载文档时提问应返回提示")
    void testAskWithoutDocument() {
        String answer = assistant.ask("什么是 AI？", true);
        assertTrue(answer.contains("请先加载文档"));
        assertEquals(0, assistant.getStats().get("提问次数"));
    }

    @Test
    @DisplayName("添加笔记后统计应增加")
    void testAddNote() {
        assistant.addNote("LLM 是一种大语言模型", "LLM");
        assistant.addNote("RAG 是检索增强生成", "RAG");

        Map<String, Object> stats = assistant.getStats();
        assertEquals(2, stats.get("学习笔记"));
    }

    @Test
    @DisplayName("getStats 应返回完整的统计信息")
    void testGetStats() {
        Map<String, Object> stats = assistant.getStats();
        assertNotNull(stats.get("会话时长"));
        assertNotNull(stats.get("加载文档"));
        assertNotNull(stats.get("提问次数"));
        assertNotNull(stats.get("学习笔记"));
        assertEquals("未加载", stats.get("当前文档"));
    }

    @Test
    @DisplayName("generateReport 应生成完整报告")
    void testGenerateReport() {
        assistant.addNote("测试概念", "test");
        assistant.ask("test question?", true);

        Map<String, Object> report = assistant.generateReport(false);

        assertNotNull(report.get("session_info"));
        assertNotNull(report.get("learning_metrics"));
        assertNotNull(report.get("memory_summary"));

        @SuppressWarnings("unchecked")
        Map<String, Object> metrics = (Map<String, Object>) report.get("learning_metrics");
        assertNotNull(metrics.get("documents_loaded"));
        assertNotNull(metrics.get("questions_asked"));
        assertNotNull(metrics.get("concepts_learned"));

        // saveToFile=false 时不应有 report_file
        assertNull(report.get("report_file"));
    }

    @Test
    @DisplayName("generateReport 支持保存到文件")
    void testGenerateReportWithFile() {
        assistant.addNote("测试概念", "test");

        Map<String, Object> report = assistant.generateReport(true);

        assertNotNull(report.get("report_file"));
        assertTrue(((String) report.get("report_file")).endsWith(".json"));
    }

    @Test
    @DisplayName("getRagStats 应返回统计信息")
    void testGetRagStats() {
        Map<String, Object> stats = assistant.getRagStats();
        assertNotNull(stats.get("text"));
        assertNotNull(stats.get("data"));
    }

    @Test
    @DisplayName("多次操作后统计应正确累计")
    void testStatsAccumulation() {
        assistant.addNote("概念1", "cat1");
        assistant.addNote("概念2", "cat2");
        assistant.addNote("概念3", "cat3");

        Map<String, Object> stats = assistant.getStats();
        assertEquals(3, stats.get("学习笔记"));
    }
}
