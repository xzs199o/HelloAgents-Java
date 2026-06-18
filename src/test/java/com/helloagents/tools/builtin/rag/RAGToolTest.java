package com.helloagents.tools.builtin.rag;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * RAG 系统测试 — 验证 Markdown 分块、文档转换、嵌入、检索等核心功能。
 */
class RAGToolTest {

    private static final Logger log = LoggerFactory.getLogger(RAGToolTest.class);

    private MarkdownChunker chunker;
    private RAGPipeline pipeline;
    private RAGTool ragTool;

    @BeforeEach
    void setUp() {
        chunker = new MarkdownChunker(256, 32);
        pipeline = new RAGPipeline(
                new DocumentConverter(), chunker,
                new TextEmbedder(), new QueryExpander(),
                new RAGPipeline.InMemoryVectorStore(384),
                "test_namespace", "test_user", 8, 0.0);
        ragTool = new RAGTool(pipeline);
    }

    // ==================== Markdown 分块 ====================

    @Test
    void testChunkSimpleMarkdown() {
        String md = "# 标题一\n\n这是第一段内容。\n\n## 子标题\n\n这是子标题下的内容。";
        List<MarkdownChunker.Chunk> chunks = chunker.chunk(md);
        assertFalse(chunks.isEmpty());
    }

    @Test
    void testChunkEmptyText() {
        assertTrue(chunker.chunk("").isEmpty());
        assertTrue(chunker.chunk(null).isEmpty());
    }

    @Test
    void testChunkWithChinese() {
        String md = "# 中文测试\n\n这是一个中文段落。\n\n## 第二个标题\n\n更多中文内容。";
        List<MarkdownChunker.Chunk> chunks = chunker.chunk(md);
        assertFalse(chunks.isEmpty());
    }

    @Test
    void testTokenEstimation() {
        assertTrue(MarkdownChunker.approxTokenLen("Hello World Test") >= 3);
        assertTrue(MarkdownChunker.approxTokenLen("你好世界测试") >= 5);
        assertTrue(MarkdownChunker.approxTokenLen("你好 Hello 世界 World") > 0);
    }

    @Test
    void testCjkDetection() {
        assertTrue(MarkdownChunker.isCjk('你'));
        assertTrue(MarkdownChunker.isCjk('世'));
        assertFalse(MarkdownChunker.isCjk('a'));
        assertFalse(MarkdownChunker.isCjk('1'));
    }

    @Test
    void testHeadingPathPreserved() {
        String md = "# 顶级\n\n内容\n\n## 二级\n\n子内容";
        List<MarkdownChunker.Chunk> chunks = chunker.chunk(md);
        boolean hasPath = chunks.stream().anyMatch(c -> c.getHeadingPath() != null);
        assertTrue(hasPath, "应有分块包含标题路径");
    }

    @Test
    void testLargeDocumentChunking() {
        StringBuilder sb = new StringBuilder("# 大型文档\n\n");
        for (int i = 1; i <= 20; i++) {
            sb.append("## 章节 ").append(i).append("\n\n")
              .append("这是第").append(i).append("章的内容，包含关键词汇用于测试分块。\n\n");
        }
        List<MarkdownChunker.Chunk> chunks = chunker.chunk(sb.toString());
        assertFalse(chunks.isEmpty(), "应生成分块");
        log.info("长文档分块: {} chunks (total chars={})", chunks.size(), sb.length());
        // 每个章节约 40 tokens，20 章约 800 tokens，分块应多于 1 个
        boolean multipleChunks = chunks.size() > 1;
        assertTrue(multipleChunks, "长文档应生成多个分块");
        for (int i = 0; i < chunks.size(); i++) {
            log.info("  分块{}: {} tokens, path={}", i,
                    MarkdownChunker.approxTokenLen(chunks.get(i).getContent()),
                    chunks.get(i).getHeadingPath());
        }
    }

    // ==================== 文本嵌入 ====================

    @Test
    void testEmbedderPreprocessing() {
        String md = "# 标题\n\n这是**加粗**和`代码`和[链接](http://example.com)";
        String processed = TextEmbedder.preprocessForEmbedding(md);
        assertFalse(processed.contains("#"));
        assertFalse(processed.contains("**"));
    }

    @Test
    void testTextEmbedderAvailable() {
        TextEmbedder embedder = new TextEmbedder();
        assertTrue(embedder.isAvailable());
        float[] vec = embedder.embed("Hello World");
        assertNotNull(vec);
        assertEquals(embedder.getDimension(), vec.length);
        boolean nonZero = false;
        for (float v : vec) { if (Math.abs(v) > 1e-6) { nonZero = true; break; } }
        assertTrue(nonZero, "向量应非零");
    }

    // ==================== RAG 管道 ====================

    @Test
    void testPipelineIndexAndSearch() {
        String md = "# RAG 测试文档\n\nRAG（检索增强生成）是一种将检索与生成相结合的技术。\n\n"
                + "## 核心组件\n\nRAG 系统由索引和检索两阶段组成。\n\n"
                + "### 索引阶段\n\n文档经过解析、分块、向量化后存入向量数据库。\n\n"
                + "### 检索阶段\n\n用户查询被向量化后在数据库中进行相似度搜索。";
        int count = pipeline.indexMarkdown(md, "test_doc.md");
        assertTrue(count > 0);
        List<RAGPipeline.SearchResult> results = pipeline.search("RAG 检索增强生成", 5);
        assertFalse(results.isEmpty(), "应检索到结果");
        for (var r : results) {
            log.info("检索结果: score={}, preview={}", r.getScore(), r.getContentPreview(60));
        }
    }

    @Test
    void testPipelineStats() {
        var stats = pipeline.getStats();
        assertNotNull(stats);
        assertEquals("test_namespace", stats.get("namespace"));
    }

    @Test
    void testRAGToolAddAndSearch() {
        var addResult = ragTool.run(Map.of("action", "add",
                "content", "# Java RAG 实现\n\n本文档描述如何使用 Java 实现 RAG 系统。\n\n"
                        + "## 关键技术\n\n向量数据库、嵌入模型、LLM。",
                "source", "java_rag_guide.md"));
        assertEquals("SUCCESS", addResult.getStatus().name());

        var searchResult = ragTool.run(Map.of("action", "search",
                "query", "Java RAG 向量数据库", "top_k", 5));
        assertEquals("SUCCESS", searchResult.getStatus().name());
    }

    @Test
    void testRAGToolList() {
        var result = ragTool.run(Map.of("action", "list"));
        assertEquals("SUCCESS", result.getStatus().name());
    }

    @Test
    void testRAGToolInvalidAction() {
        var result = ragTool.run(Map.of("action", "invalid"));
        assertEquals("ERROR", result.getStatus().name());
    }

    @Test
    void testRAGToolMissingAction() {
        var result = ragTool.run(Map.of());
        assertEquals("ERROR", result.getStatus().name());
    }

    // ==================== 文档转换 ====================

    @Test
    void testDocumentConverterBasic() {
        DocumentConverter converter = new DocumentConverter();
        assertTrue(converter.isSupported("test.txt"));
        assertTrue(converter.isSupported("test.pdf"));
        assertTrue(converter.isSupported("test.java"));
        assertTrue(converter.isSupported("test.md"));
        assertFalse(converter.isSupported("test.unknown"));
    }

    @Test
    void testDocumentConverterTextFile() throws IOException {
        Path tempFile = Files.createTempFile("rag_test_", ".txt");
        Files.writeString(tempFile, "Hello RAG World!\n这是测试内容。");
        DocumentConverter converter = new DocumentConverter();
        String markdown = converter.convertToMarkdown(tempFile.toString());
        assertFalse(markdown.isBlank());
        assertTrue(markdown.contains("Hello RAG World"));
        Files.deleteIfExists(tempFile);
    }

    @Test
    void testDocumentConverterNonExistent() {
        DocumentConverter converter = new DocumentConverter();
        assertEquals("", converter.convertToMarkdown("/nonexistent/file.pdf"));
    }

    // ==================== 中文支持 ====================

    @Test
    void testChineseDocument() {
        var addResult = ragTool.run(Map.of("action", "add",
                "content", "# 人工智能介绍\n\n人工智能（AI）是计算机科学的一个分支。"
                        + "它企图了解智能的实质，并生产出新的智能机器。\n\n"
                        + "## 机器学习\n\n机器学习是人工智能的核心。\n\n"
                        + "## 深度学习\n\n深度学习使用多层神经网络。",
                "source", "ai_intro.md"));
        assertEquals("SUCCESS", addResult.getStatus().name());

        var searchResult = ragTool.run(Map.of("action", "search",
                "query", "什么是深度学习", "top_k", 3));
        assertEquals("SUCCESS", searchResult.getStatus().name());
        log.info("中文搜索结果:\n{}", searchResult.getText());
    }
}
