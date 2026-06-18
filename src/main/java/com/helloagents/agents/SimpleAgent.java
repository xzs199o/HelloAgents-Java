package com.helloagents.agents;

import com.helloagents.context.HistoryStore;
import com.helloagents.core.config.HelloAgentsConfig;
import com.helloagents.core.llm.HelloAgentsLLM;
import com.helloagents.core.llm.LLMToolResponse;
import com.helloagents.core.llm.ToolCall;
import com.helloagents.core.message.Message;
import com.helloagents.tools.ToolRegistry;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 简单 Agent — 纯对话 + 可选 Function Calling 工具调用。
 * <p>
 * 对应 Python: {@code hello_agents/agents/simple_agent.py SimpleAgent}
 * <p>
 * 特性：
 * <ul>
 *   <li>纯对话模式（无工具）</li>
 *   <li>Function Calling 工具调用（可选）</li>
 *   <li>自动多轮工具调用</li>
 * </ul>
 */
public class SimpleAgent extends Agent {

    private final boolean enableToolCalling;
    private final int maxToolIterations;

    public SimpleAgent(String name, HelloAgentsLLM llm) {
        this(name, llm, null, null, null, true, 3);
    }

    public SimpleAgent(String name, HelloAgentsLLM llm, String systemPrompt) {
        this(name, llm, systemPrompt, null, null, true, 3);
    }

    /**
     * 完整构造器（无 HistoryStore，向后兼容）。
     */
    public SimpleAgent(String name, HelloAgentsLLM llm, String systemPrompt,
                       HelloAgentsConfig config, ToolRegistry toolRegistry,
                       boolean enableToolCalling, int maxToolIterations) {
        super(name, llm, systemPrompt, config, toolRegistry);
        this.enableToolCalling = enableToolCalling && toolRegistry != null;
        this.maxToolIterations = maxToolIterations;
    }

    /**
     * 完整构造器（含 HistoryStore，支持按 userId 隔离历史）。
     */
    public SimpleAgent(String name, HelloAgentsLLM llm, String systemPrompt,
                       HelloAgentsConfig config, ToolRegistry toolRegistry,
                       boolean enableToolCalling, int maxToolIterations,
                       HistoryStore historyStore) {
        super(name, llm, systemPrompt, config, toolRegistry, historyStore);
        this.enableToolCalling = enableToolCalling && toolRegistry != null;
        this.maxToolIterations = maxToolIterations;
    }

    @Override
    public String run(String sessionId, String inputText) {
        LocalDateTime sessionStart = LocalDateTime.now();

        // 构建消息（按 userId 隔离）
        List<Map<String, Object>> messages = buildMessages(sessionId, inputText);

        // 记录用户消息（按 userId 隔离）
        addMessage(sessionId, Message.userMessage(inputText));

        // 如果没有启用工具调用，直接返回 LLM 响应
        if (!enableToolCalling) {
            LLMToolResponse response = getLlm().invokeWithTools(messages, List.of(), "none");
            String responseText = response.getContent() != null ? response.getContent() : "";

            addMessage(sessionId, Message.assistantMessage(responseText));
            return responseText;
        }

        // 启用工具调用模式
        List<Map<String, Object>> toolSchemas = buildToolSchemas();
        int currentIteration = 0;
        String finalResponse = "";

        while (currentIteration < maxToolIterations) {
            currentIteration++;

            try {
                LLMToolResponse response = getLlm().invokeWithTools(
                        messages, toolSchemas, "auto"
                );

                // 处理工具调用
                List<ToolCall> toolCalls = response.getToolCalls();
                if (toolCalls == null || toolCalls.isEmpty()) {
                    // 没有工具调用，直接返回文本响应
                    finalResponse = response.getContent() != null ? response.getContent() : "";
                    addMessage(sessionId, Message.assistantMessage(finalResponse));

                    // 记录会话结束
                    if (getTraceLogger() != null) {
                        long duration = ChronoUnit.SECONDS.between(sessionStart, LocalDateTime.now());
                        getTraceLogger().logEvent("session_end", Map.of(
                                "duration", duration,
                                "final_answer", finalResponse,
                                "status", "success"
                        ));
                        getTraceLogger().finalizeLog();
                    }

                    return finalResponse;
                }

                // 将助手消息添加到历史
                Map<String, Object> assistantMsg = new LinkedHashMap<>();
                assistantMsg.put("role", "assistant");
                assistantMsg.put("content", response.getContent());

                List<Map<String, Object>> toolCallDicts = new ArrayList<>();
                for (ToolCall tc : toolCalls) {
                    Map<String, Object> tcDict = new LinkedHashMap<>();
                    tcDict.put("id", tc.getId());
                    tcDict.put("type", "function");
                    tcDict.put("function", Map.of(
                            "name", tc.getName(),
                            "arguments", tc.getArguments()
                    ));
                    toolCallDicts.add(tcDict);
                }
                assistantMsg.put("tool_calls", toolCallDicts);
                messages.add(assistantMsg);

                // 执行每个工具调用
                for (ToolCall tc : toolCalls) {
                    String toolName = tc.getName();
                    Map<String, Object> arguments;
                    try {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> parsed = new com.fasterxml.jackson.databind.ObjectMapper()
                                .readValue(tc.getArguments(), Map.class);
                        arguments = parsed;
                    } catch (Exception e) {
                        arguments = Map.of("input", tc.getArguments());
                    }

                    // 记录工具调用
                    if (getTraceLogger() != null) {
                        getTraceLogger().logEvent("tool_call", Map.of(
                                "tool_name", toolName,
                                "tool_call_id", tc.getId(),
                                "args", arguments
                        ), currentIteration);
                    }

                    // 执行工具
                    String result = executeToolCall(toolName, arguments);

                    // 记录工具结果
                    if (getTraceLogger() != null) {
                        getTraceLogger().logEvent("tool_result", Map.of(
                                "tool_name", toolName,
                                "tool_call_id", tc.getId(),
                                "result", result
                        ), currentIteration);
                    }

                    // 添加工具结果到消息
                    messages.add(Map.of(
                            "role", "tool",
                            "tool_call_id", tc.getId(),
                            "content", result
                    ));
                }

            } catch (Exception e) {
                System.out.println("❌ LLM 调用失败: " + e.getMessage());
                if (getTraceLogger() != null) {
                    getTraceLogger().logEvent("error", Map.of(
                            "error_type", "LLM_ERROR",
                            "message", e.getMessage()
                    ), currentIteration);
                }
                break;
            }
        }

        if (finalResponse.isEmpty()) {
            finalResponse = "抱歉，我无法在限定步数内完成这个任务。";
            addMessage(sessionId, Message.assistantMessage(finalResponse));
        }

        // 记录会话结束
        if (getTraceLogger() != null) {
            long duration = ChronoUnit.SECONDS.between(sessionStart, LocalDateTime.now());
            getTraceLogger().logEvent("session_end", Map.of(
                    "duration", duration,
                    "final_answer", finalResponse,
                    "status", finalResponse.isEmpty() ? "timeout" : "success"
            ));
            getTraceLogger().finalizeLog();
        }

        return finalResponse;
    }
}
