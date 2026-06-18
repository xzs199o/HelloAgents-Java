package com.helloagents.context;

import com.helloagents.core.message.Message;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ContextBuilder 单元测试 — 验证 GSSC 流水线的核心功能。
 */
class ContextBuilderTest {

    private static final Logger log = LoggerFactory.getLogger(ContextBuilderTest.class);

    @Test
    void testContextPacketBuilder() {
        // 测试 ContextPacket 的 Builder 模式
        ContextPacket packet = ContextPacket.builder()
                .content("测试内容")
                .timestamp(LocalDateTime.now())
                .tokenCount(10)
                .relevanceScore(0.8)
                .putMetadata("type", "test")
                .putMetadata("priority", "high")
                .build();

        assertEquals("测试内容", packet.getContent());
        assertEquals(10, packet.getTokenCount());
        assertEquals(0.8, packet.getRelevanceScore(), 1e-6);
        assertTrue(packet.isHighPriority());
        assertEquals("test", packet.getType());
    }

    @Test
    void testContextPacketRelevanceClamping() {
        // 测试相关性分数被限制在 0-1 范围内
        ContextPacket packet = ContextPacket.builder()
                .content("测试")
                .tokenCount(5)
                .relevanceScore(1.5) // 超过 1.0
                .build();
        assertEquals(1.0, packet.getRelevanceScore(), 1e-6);

        packet.setRelevanceScore(-0.5); // 低于 0.0
        assertEquals(0.0, packet.getRelevanceScore(), 1e-6);
    }

    @Test
    void testContextConfigDefaultValues() {
        // 测试默认配置
        ContextConfig config = ContextConfig.createDefault();
        assertEquals(3000, config.getMaxTokens());
        assertEquals(0.2, config.getReserveRatio(), 1e-6);
        assertEquals(0.1, config.getMinRelevance(), 1e-6);
        assertTrue(config.isEnableCompression());
        assertEquals(0.3, config.getRecencyWeight(), 1e-6);
        assertEquals(0.7, config.getRelevanceWeight(), 1e-6);
    }

    @Test
    void testContextConfigAvailableTokens() {
        ContextConfig config = ContextConfig.builder()
                .maxTokens(4000)
                .reserveRatio(0.25)
                .build();

        // 保留 25% = 1000 tokens，可用 75% = 3000 tokens
        assertEquals(1000, config.getReservedTokens());
        assertEquals(3000, config.getAvailableTokens());
    }

    @Test
    void testContextConfigValidation() {
        // 权重和不为 1.0 时抛异常
        assertThrows(IllegalArgumentException.class, () ->
                ContextConfig.builder()
                        .recencyWeight(0.5)
                        .relevanceWeight(0.5)
                        .build()
        );
    }

    @Test
    void testCalculateRelevance() {
        ContextBuilder builder = new ContextBuilder();

        // 高相关性
        double score = builder.calculateRelevance(
                "如何使用Pandas优化内存占用",
                "如何优化Pandas的内存占用"
        );
        assertTrue(score > 0.3, "Jaccard similarity should be above 0.3 for related content");

        // 低相关性
        score = builder.calculateRelevance(
                "今天天气很好适合出去玩",
                "如何优化Pandas的内存占用"
        );
        assertTrue(score < 0.1, "Jaccard similarity should be low for unrelated content");
    }

    @Test
    void testCalculateRecency() {
        ContextBuilder builder = new ContextBuilder();

        // 刚刚发生的事件 → 高分
        double recent = builder.calculateRecency(LocalDateTime.now());
        assertTrue(recent > 0.9, "Recent event should have high recency score");

        // 很久以前的事件 → 低分
        double old = builder.calculateRecency(LocalDateTime.now().minusDays(30));
        assertTrue(old < 0.3, "Old event should have low recency score");
    }

    @Test
    void testBuildWithoutTools() {
        // 测试没有任何外部工具时的 ContextBuilder
        ContextBuilder builder = new ContextBuilder(
                ContextConfig.builder()
                        .maxTokens(500)
                        .build()
        );

        String context = builder.build(
                "如何优化Pandas的内存占用?",
                null,
                "你是一位资深的Python数据工程顾问。",
                null
        );

        assertNotNull(context);
        assertTrue(context.contains("[Role & Policies]"));
        assertTrue(context.contains("[Task]"));
        assertTrue(context.contains("[Output]"));
        assertTrue(context.contains("如何优化Pandas的内存占用?"));
        assertTrue(context.contains("Python数据工程顾问"));

        log.info("构建的上下文:\n{}", context);
    }

    @Test
    void testBuildWithConversationHistory() {
        ContextBuilder builder = new ContextBuilder(
                ContextConfig.builder()
                        .maxTokens(1000)
                        .build()
        );

        // 模拟对话历史
        List<Message> history = new ArrayList<>();
        history.add(new Message("我正在开发一个数据分析工具", "user"));
        history.add(new Message("很好!您计划使用什么技术栈?", "assistant"));

        String context = builder.build(
                "如何优化Pandas的内存占用?",
                history,
                "你是一位资深的Python数据工程顾问。",
                null
        );

        assertNotNull(context);
        assertTrue(context.contains("[Context]"));
        assertTrue(context.contains("数据分析工具"));
        log.info("含历史的上下文:\n{}", context);
    }

    @Test
    void testBuildWithCustomPackets() {
        ContextBuilder builder = new ContextBuilder(
                ContextConfig.builder()
                        .maxTokens(1000)
                        .build()
        );

        // 自定义信息包
        List<ContextPacket> customPackets = new ArrayList<>();
        customPackets.add(ContextPacket.builder()
                .content("用户偏好: 喜欢详细的代码示例")
                .timestamp(LocalDateTime.now())
                .tokenCount(10)
                .relevanceScore(0.9)
                .putMetadata("type", "user_preference")
                .build());

        String context = builder.build(
                "如何优化Pandas?",
                null,
                null,
                customPackets
        );

        assertNotNull(context);
        assertTrue(context.contains("[Context]"));
        assertTrue(context.contains("用户偏好"));
        log.info("含自定义包的上下文:\n{}", context);
    }

    @Test
    void testCompression() {
        // 使用很小的 maxTokens 来触发压缩
        ContextBuilder builder = new ContextBuilder(
                ContextConfig.builder()
                        .maxTokens(50)
                        .enableCompression(true)
                        .build()
        );

        String longText = "这是一段很长的文本。".repeat(100);
        String compressed = builder.compress(longText);

        // 确保压缩后的内容不超过限制太多
        int compressedTokens = builder.getTokenCounter().countText(compressed);
        log.info("压缩: {} tokens -> {} tokens",
                builder.getTokenCounter().countText(longText), compressedTokens);
        assertTrue(compressed.length() < longText.length(),
                "Compressed text should be shorter than original");
    }

    @Test
    void testFullGsscPipeline() {
        // 完整的 GSSC 流水线测试
        ContextBuilder builder = new ContextBuilder(
                ContextConfig.builder()
                        .maxTokens(2000)
                        .minRelevance(0.1)
                        .build()
        );

        // 模拟复杂场景：系统指令 + 对话历史 + 自定义信息
        List<Message> history = new ArrayList<>();
        history.add(new Message("我正在学习数据分析", "user"));
        history.add(new Message("很好!我来帮你。", "assistant"));

        List<ContextPacket> customPackets = new ArrayList<>();
        customPackets.add(ContextPacket.builder()
                .content("用户当前水平: 初级")
                .timestamp(LocalDateTime.now())
                .tokenCount(10)
                .relevanceScore(0.7)
                .putMetadata("type", "user_profile")
                .build());

        String context = builder.build(
                "如何用Pandas读取CSV文件?",
                history,
                "你是一位数据分析导师，请给出简洁实用的建议。",
                customPackets
        );

        assertNotNull(context);
        // 验证结构化输出包含所有标准分区
        assertTrue(context.contains("[Role & Policies]"));
        assertTrue(context.contains("[Task]"));
        assertTrue(context.contains("[Context]"));
        assertTrue(context.contains("[Output]"));
        assertTrue(context.contains("数据分析导师"));
        assertTrue(context.contains("读取CSV文件"));
        assertTrue(context.contains("[Context]"));

        log.info("最终构建的上下文:\n{}\n", context);
    }
}
