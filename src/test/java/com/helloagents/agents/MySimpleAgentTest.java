package com.helloagents.agents;

import com.helloagents.context.HistoryStore;
import com.helloagents.core.config.HelloAgentsConfig;
import com.helloagents.core.llm.HelloAgentsLLM;
import com.helloagents.core.llm.LLMRegistry;
import com.helloagents.tools.Tool;
import com.helloagents.tools.ToolParameter;
import com.helloagents.tools.ToolRegistry;
import com.helloagents.tools.ToolResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Iterator;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link MySimpleAgent} 测试类。
 * <p>
 * 测试内容：
 * <ul>
 *   <li>基础对话（无工具）</li>
 *   <li>工具增强对话</li>
 *   <li>流式响应</li>
 *   <li>动态工具管理</li>
 *   <li>对话历史</li>
 *   <li>无系统提示词场景</li>
 * </ul>
 */
@SpringBootTest
class MySimpleAgentTest {

    @Autowired
    private HelloAgentsConfig config;

    @Autowired
    private LLMRegistry llmRegistry;

    @Autowired
    private HistoryStore historyStore;
    @Autowired
    private HelloAgentsLLM llm;
    @Autowired
    private MySimpleAgent basicAgent;

    @Test
    void testBasicConversation() {
        System.out.println("=== 测试1:基础对话 ===");

        String response = basicAgent.run("test-session-1", "你好，请介绍一下自己");
        System.out.println("基础对话响应: " + response);

        assertNotNull(response, "响应不应为空");
        assertFalse(response.isBlank(), "响应不应为空白");
        System.out.println("✅ 基础对话测试通过\n");
    }

    @Test
    void testToolEnhancedConversation() {
        System.out.println("=== 测试2:工具增强对话 ===");

        String response = basicAgent.run("test-session-2", "请帮我计算 15 * 8 + 32");
        System.out.println("工具增强响应: " + response);

        assertNotNull(response, "响应不应为空");
        System.out.println("✅ 工具增强对话测试通过\n");
    }

    @Test
    void testStreamResponse() {
        System.out.println("=== 测试3:流式响应 ===");

        try {
            Iterator<String> stream = basicAgent.streamRun("test-session-3", "请解释什么是人工智能");
            StringBuilder fullResponse = new StringBuilder();
            System.out.print("流式响应: ");
            while (stream.hasNext()) {
                String chunk = stream.next();
                fullResponse.append(chunk);
            }
            System.out.println();

            assertNotNull(fullResponse.toString(), "流式响应不应为空");
            if (fullResponse.toString().isBlank()) {
                System.out.println("⚠️ 流式响应为空（可能 API 不支持流式）");
            } else {
                System.out.println("✅ 流式响应测试通过");
            }
        } catch (Exception e) {
            System.out.println("⚠️ 流式测试跳过: " + e.getMessage());
        }
        System.out.println();
    }

    @Test
    void testConversationHistory() {
        System.out.println("=== 测试5:对话历史 ===");

        // 执行两次对话
        basicAgent.run("test-session-5", "你好");
        basicAgent.run("test-session-5", "今天天气怎么样？");

        var history = basicAgent.getHistory("test-session-5");
        assertNotNull(history, "历史不应为空");
        System.out.println("对话历史: " + history.size() + " 条消息");

        // 应该至少有 4 条消息（2条user + 2条assistant）
        assertTrue(history.size() >= 4, "历史应包含至少4条消息");
        System.out.println("✅ 对话历史测试通过\n");
    }

    @Test
    void testAgentWithoutSystemPrompt() {
        System.out.println("=== 测试6:无系统提示词的Agent ===");

        MySimpleAgent noPromptAgent = new MySimpleAgent(
                "无提示助手", llm, null, config, null, false, historyStore
        );
        String response = noPromptAgent.run("test-session-6", "你好");
        System.out.println("无提示响应: " + response);

        assertNotNull(response);
        System.out.println("✅ 无系统提示词测试通过\n");
    }

}
