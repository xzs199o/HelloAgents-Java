package com.helloagents.agents;

import com.helloagents.context.ContextBuilder;
import com.helloagents.context.ContextConfig;
import com.helloagents.context.ContextPacket;
import com.helloagents.core.config.HelloAgentsConfig;
import com.helloagents.core.llm.HelloAgentsLLM;
import com.helloagents.core.message.Message;
import com.helloagents.tools.ToolRegistry;
import com.helloagents.tools.builtin.MemoryTool;
import com.helloagents.tools.builtin.NoteTool;
import com.helloagents.tools.builtin.rag.RAGTool;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 具有上下文感知能力的 Agent — 使用 ContextBuilder 自动构建优化的上下文。
 * <p>
 * 对应 Python: {@code hello_agents/context/context_builder.py ContextAwareAgent}
 * <p>
 * 继承自 {@link SimpleAgent}，在每次运行时：
 * <ol>
 *   <li>使用 ContextBuilder 汇集记忆、RAG 知识、对话历史等信息</li>
 *   <li>基于相关性和新近性评分，选择最优信息</li>
 *   <li>组织成结构化的上下文模板作为系统提示词</li>
 *   <li>将重要交互记录到记忆系统</li>
 * </ol>
 */
public class ContextAwareAgent extends SimpleAgent {

    private static final Logger log = LoggerFactory.getLogger(ContextAwareAgent.class);

    /** 上下文构建器 */
    private final ContextBuilder contextBuilder;

    /** 记忆工具（可选） */
    private final MemoryTool memoryTool;

    // ==================== 构造方法 ====================

    public ContextAwareAgent(String name, HelloAgentsLLM llm) {
        this(name, llm, null, null, null, true, 3, null, null, null);
    }

    public ContextAwareAgent(String name, HelloAgentsLLM llm, String systemPrompt) {
        this(name, llm, systemPrompt, null, null, true, 3, null, null, null);
    }

    public ContextAwareAgent(String name, HelloAgentsLLM llm, String systemPrompt,
                              HelloAgentsConfig config, ToolRegistry toolRegistry,
                              boolean enableToolCalling, int maxToolIterations,
                              MemoryTool memoryTool, RAGTool ragTool, NoteTool noteTool) {
        super(name, llm, systemPrompt, config, toolRegistry, enableToolCalling, maxToolIterations);

        this.memoryTool = memoryTool;

        // 创建 ContextBuilder
        ContextConfig contextConfig = ContextConfig.builder()
                .maxTokens(4000)
                .reserveRatio(0.2)
                .minRelevance(0.2)
                .enableCompression(true)
                .build();

        this.contextBuilder = new ContextBuilder(memoryTool, ragTool, noteTool, contextConfig);
    }

    // ==================== 运行逻辑 ====================

    @Override
    public String run(String sessionId, String inputText) {
        // 1. 使用 ContextBuilder 构建优化的上下文
        String optimizedContext = buildOptimizedContext(sessionId, inputText);
        String originalSystemPrompt = getSystemPrompt();

        try {
            // 2. 用优化后的上下文替换系统提示词
            String fullSystemPrompt;
            if (originalSystemPrompt != null && !originalSystemPrompt.isBlank()) {
                fullSystemPrompt = optimizedContext + "\n\n---\n\n额外约束:\n" + originalSystemPrompt;
            } else {
                fullSystemPrompt = optimizedContext;
            }
            setSystemPrompt(fullSystemPrompt);

            // 3. 调用父类 SimpleAgent 的执行逻辑
            String result = super.run(sessionId, inputText);

            // 4. 将重要交互记录到记忆系统
            recordToMemory(sessionId, inputText, result);

            return result;

        } finally {
            // 5. 恢复原始系统提示词
            setSystemPrompt(originalSystemPrompt);
        }
    }

    /**
     * 使用 ContextBuilder 构建优化的上下文。
     */
    private String buildOptimizedContext(String sessionId, String userQuery) {
        // 获取对话历史
        List<Message> history = getHistory(sessionId);

        // 转换为 Message 列表（ContextBuilder 使用 Message 类型）
        List<Message> conversationHistory = new ArrayList<>();
        if (history != null) {
            conversationHistory.addAll(history);
        }

        // 获取原始系统指令
        String systemInstructions = getSystemPrompt();

        // 添加自定义信息包（当前会话信息）
        List<ContextPacket> customPackets = new ArrayList<>();
        customPackets.add(ContextPacket.builder()
                .content("会话ID: " + sessionId + "\n当前时间: " + LocalDateTime.now())
                .timestamp(LocalDateTime.now())
                .tokenCount(contextBuilder.getTokenCounter().countText("会话信息"))
                .relevanceScore(0.8)
                .putMetadata("type", "session_info")
                .build());

        // 构建上下文
        return contextBuilder.build(
                userQuery,
                conversationHistory,
                systemInstructions,
                customPackets
        );
    }

    /**
     * 将重要交互记录到记忆系统。
     */
    private void recordToMemory(String sessionId, String userQuery, String response) {
        if (memoryTool == null) {
            return;
        }

        try {
            // 摘要记录（截取前 200 字符）
            String summary = response.length() > 200 ? response.substring(0, 200) + "..." : response;

            memoryTool.run(java.util.Map.of(
                    "action", "add",
                    "content", "Q: " + userQuery + "\nA: " + summary,
                    "memory_type", "episodic",
                    "importance", 0.6,
                    "session_id", sessionId
            ));
        } catch (Exception e) {
            // 记忆记录失败不影响主流程
            log.warn("[ContextAwareAgent] 记忆记录失败: {}", e.getMessage());
        }
    }

    // ==================== Getters ====================

    public ContextBuilder getContextBuilder() { return contextBuilder; }
    public MemoryTool getMemoryTool() { return memoryTool; }
}
