package com.helloagents.agents;

import com.fasterxml.jackson.databind.ObjectMapper;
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
 * ReAct Agent — 基于 Function Calling 的推理与行动循环。
 * <p>
 * 对应 Python: {@code hello_agents/agents/react_agent.py ReActAgent}
 * <p>
 * 核心改进：
 * <ul>
 *   <li>使用 OpenAI Function Calling（结构化输出）</li>
 *   <li>支持 Thought 工具（显式推理）</li>
 *   <li>支持 Finish 工具（结束流程）</li>
 *   <li>无需正则解析，解析成功率 99%+</li>
 * </ul>
 */
public class ReActAgent extends Agent {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    public static final String DEFAULT_REACT_SYSTEM_PROMPT = """
            你是一个具备推理和行动能力的 AI 助手。

            ## 工作流程
            你可以通过调用工具来完成任务：

            1. **Thought 工具**：用于记录你的推理过程和分析
               - 在需要思考时调用
               - 参数：reasoning（你的推理内容）

            2. **业务工具**：用于获取信息或执行操作
               - 根据任务需求选择合适的工具
               - 可以多次调用不同工具

            3. **Finish 工具**：用于返回最终答案
               - 当你有足够信息得出结论时调用
               - 参数：answer（最终答案）

            ## 重要提醒
            - 主动使用 Thought 工具记录推理过程
            - 可以多次调用工具获取信息
            - 只有在确信有足够信息时才调用 Finish
            """;

    private final int maxSteps;
    private final Set<String> builtinTools = Set.of("Thought", "Finish");

    // 运行时状态
    private int currentStep = 0;
    private int totalTokens = 0;

    public ReActAgent(String name, HelloAgentsLLM llm) {
        this(name, llm, null, null, null, 5);
    }

    public ReActAgent(String name, HelloAgentsLLM llm, String systemPrompt) {
        this(name, llm, systemPrompt, null, null, 5);
    }

    public ReActAgent(String name, HelloAgentsLLM llm, String systemPrompt,
                      HelloAgentsConfig config, ToolRegistry toolRegistry, int maxSteps) {
        super(name, llm, systemPrompt != null ? systemPrompt : DEFAULT_REACT_SYSTEM_PROMPT, config, toolRegistry);
        this.maxSteps = maxSteps;
    }

    /**
     * 完整构造器（含 HistoryStore，支持按 sessionId 隔离历史）。
     */
    public ReActAgent(String name, HelloAgentsLLM llm, String systemPrompt,
                      HelloAgentsConfig config, ToolRegistry toolRegistry, int maxSteps,
                      HistoryStore historyStore) {
        super(name, llm, systemPrompt != null ? systemPrompt : DEFAULT_REACT_SYSTEM_PROMPT,
                config, toolRegistry, historyStore);
        this.maxSteps = maxSteps;
    }

    @Override
    public String run(String sessionId, String inputText) {
        return run(sessionId, inputText, Map.of());
    }

    /**
     * 运行 ReAct Agent。
     *
     * @param inputText 用户问题
     * @param kwargs    额外参数（传递给 LLM）
     * @return 最终答案
     */
    public String run(String inputText, Map<String, Object> kwargs) {
        return run("default", inputText, kwargs);
    }

    /**
     * 运行 ReAct Agent（按 sessionId 隔离历史）。
     */
    public String run(String sessionId, String inputText, Map<String, Object> kwargs) {
        LocalDateTime sessionStart = LocalDateTime.now();
        currentStep = 0;
        totalTokens = 0;

        try {
            String finalAnswer = runImpl(sessionId, inputText, sessionStart, kwargs);

            // 更新元数据
            getSessionMetadata().put("total_steps", currentStep);
            getSessionMetadata().put("total_tokens", totalTokens);

            return finalAnswer;

        } catch (Exception e) {
            System.out.println("\n❌ 发生错误: " + e.getMessage());
            if (getSessionStore() != null) {
                try {
                    String filepath = saveSession(sessionId, "session-error");
                    System.out.println("✅ 会话已保存: " + filepath);
                } catch (Exception se) {
                    System.out.println("❌ 保存失败: " + se.getMessage());
                }
            }
            throw e;
        }
    }

    private String runImpl(String sessionId, String inputText, LocalDateTime sessionStart, Map<String, Object> kwargs) {
        // 构建消息列表（按 sessionId 隔离）
        List<Map<String, Object>> messages = buildMessages(sessionId, inputText);

        // 构建工具 schemas（包含内置工具和用户工具）
        List<Map<String, Object>> toolSchemas = buildReActToolSchemas();

        // 记录用户消息（按 sessionId）
        addMessage(sessionId, Message.userMessage(inputText));
        if (getTraceLogger() != null) {
            getTraceLogger().logEvent("message_written", Map.of("role", "user", "content", inputText));
        }

        System.out.println("\n🤖 " + getName() + " 开始处理问题: " + inputText);

        while (currentStep < maxSteps) {
            currentStep++;
            System.out.println("\n--- 第 " + currentStep + " 步 ---");

            // 调用 LLM（Function Calling）
            LLMToolResponse response;
            try {
                response = getLlm().invokeWithTools(messages, toolSchemas, "auto", kwargs);
            } catch (Exception e) {
                System.out.println("❌ LLM 调用失败: " + e.getMessage());
                if (getTraceLogger() != null) {
                    getTraceLogger().logEvent("error", Map.of(
                            "error_type", "LLM_ERROR",
                            "message", e.getMessage()
                    ), currentStep);
                }
                break;
            }

            // 累计 tokens
            if (response.getUsage() != null) {
                totalTokens += response.getUsage().getOrDefault("total_tokens", 0);
            }

            // 记录模型输出
            if (getTraceLogger() != null) {
                getTraceLogger().logEvent("model_output", Map.of(
                        "content", response.getContent() != null ? response.getContent() : "",
                        "tool_calls", response.hasToolCalls() ? response.getToolCalls().size() : 0
                ), currentStep);
            }

            // 处理工具调用
            List<ToolCall> toolCalls = response.getToolCalls();
            if (toolCalls == null || toolCalls.isEmpty()) {
                // 没有工具调用，直接返回文本响应
                String finalAnswer = response.getContent() != null ? response.getContent() : "抱歉，我无法回答这个问题。";
                System.out.println("💬 直接回复: " + finalAnswer);

                addMessage(sessionId, Message.assistantMessage(finalAnswer));
                finalizeSession(sessionStart, currentStep, finalAnswer, "success");
                return finalAnswer;
            }

            // 将助手消息添加到历史
            messages.add(buildAssistantMessage(response));

            // 执行所有工具调用
            boolean finished = false;
            for (ToolCall toolCall : toolCalls) {
                try {
                    String result = processToolCall(sessionId, toolCall, currentStep);
                    // 添加工具结果到消息
                    messages.add(Map.of(
                            "role", "tool",
                            "tool_call_id", toolCall.getId(),
                            "content", result
                    ));
                } catch (FinishException fe) {
                    addMessage(sessionId, Message.assistantMessage(fe.getAnswer()));
                    finalizeSession(sessionStart, currentStep, fe.getAnswer(), "success");
                    return fe.getAnswer();
                }
            }
            if (finished) break;
        }

        // 达到最大步数
        System.out.println("⏰ 已达到最大步数，流程终止。");
        String finalAnswer = "抱歉，我无法在限定步数内完成这个任务。";
        addMessage(sessionId, Message.assistantMessage(finalAnswer));
        finalizeSession(sessionStart, currentStep, finalAnswer, "timeout");
        return finalAnswer;
    }

    /**
     * 处理单个工具调用。
     */
    private String processToolCall(String sessionId, ToolCall toolCall, int step) {
        String toolName = toolCall.getName();
        String toolCallId = toolCall.getId();

        // 解析参数
        Map<String, Object> arguments;
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> parsed = OBJECT_MAPPER.readValue(toolCall.getArguments(), Map.class);
            arguments = parsed;
        } catch (Exception e) {
            arguments = Map.of("input", toolCall.getArguments());
        }

        // 记录工具调用
        if (getTraceLogger() != null) {
            getTraceLogger().logEvent("tool_call", Map.of(
                    "tool_name", toolName,
                    "tool_call_id", toolCallId,
                    "args", arguments
            ), step);
        }

        // 检查是否是内置工具
        if (builtinTools.contains(toolName)) {
            Map<String, Object> result = handleBuiltinTool(toolName, arguments);
            System.out.println("🔧 " + toolName + ": " + result.get("content"));

            if (getTraceLogger() != null) {
                getTraceLogger().logEvent("tool_result", Map.of(
                        "tool_name", toolName,
                        "tool_call_id", toolCallId,
                        "status", "success",
                        "result", result.get("content")
                ), step);
            }

            // 检查是否是 Finish
            if ("Finish".equals(toolName) && Boolean.TRUE.equals(result.get("finished"))) {
                String finalAnswer = (String) result.get("final_answer");
                System.out.println("🎉 最终答案: " + finalAnswer);

                addMessage(sessionId, Message.assistantMessage(finalAnswer));
                finalizeSession(LocalDateTime.now().minus(1, ChronoUnit.SECONDS),
                        currentStep, finalAnswer, "success");
                throw new FinishException(finalAnswer);
            }

            return (String) result.get("content");
        } else {
            // 用户工具
            System.out.println("🎬 调用工具: " + toolName + "(" + arguments + ")");

            String result = executeToolCall(toolName, arguments);

            if (getTraceLogger() != null) {
                getTraceLogger().logEvent("tool_result", Map.of(
                        "tool_name", toolName,
                        "tool_call_id", toolCallId,
                        "result", result
                ), step);
            }

            if (result.startsWith("错误")) {
                System.out.println(result);
            } else {
                System.out.println("👀 观察: " + result);
            }

            return result;
        }
    }

    /**
     * 处理内置工具调用。
     */
    private Map<String, Object> handleBuiltinTool(String toolName, Map<String, Object> arguments) {
        if ("Thought".equals(toolName)) {
            String reasoning = (String) arguments.getOrDefault("reasoning", "");
            return Map.of("content", "推理: " + reasoning, "finished", false);
        } else if ("Finish".equals(toolName)) {
            String answer = (String) arguments.getOrDefault("answer", "");
            return Map.of(
                    "content", "最终答案: " + answer,
                    "finished", true,
                    "final_answer", answer
            );
        }
        return Map.of("content", "未知的内置工具: " + toolName, "finished", false);
    }

    /**
     * 构建 ReAct 工具 schemas（包含内置工具）。
     */
    private List<Map<String, Object>> buildReActToolSchemas() {
        List<Map<String, Object>> schemas = new ArrayList<>();

        // 1. Thought 工具
        schemas.add(Map.of(
                "type", "function",
                "function", Map.of(
                        "name", "Thought",
                        "description", "分析问题，制定策略，记录推理过程。在需要思考时调用此工具。",
                        "parameters", Map.of(
                                "type", "object",
                                "properties", Map.of(
                                        "reasoning", Map.of(
                                                "type", "string",
                                                "description", "你的推理过程和分析"
                                        )
                                ),
                                "required", List.of("reasoning")
                        )
                )
        ));

        // 2. Finish 工具
        schemas.add(Map.of(
                "type", "function",
                "function", Map.of(
                        "name", "Finish",
                        "description", "当你有足够信息得出结论时，使用此工具返回最终答案。",
                        "parameters", Map.of(
                                "type", "object",
                                "properties", Map.of(
                                        "answer", Map.of(
                                                "type", "string",
                                                "description", "最终答案"
                                        )
                                ),
                                "required", List.of("answer")
                        )
                )
        ));

        // 3. 用户工具
        if (getToolRegistry() != null) {
            schemas.addAll(getToolRegistry().getAllToolSchemas());
        }

        return schemas;
    }

    /**
     * 构建助手消息（含 tool_calls）。
     */
    private Map<String, Object> buildAssistantMessage(LLMToolResponse response) {
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("role", "assistant");
        msg.put("content", response.getContent() != null ? response.getContent() : "");

        List<Map<String, Object>> toolCallDicts = new ArrayList<>();
        for (ToolCall tc : response.getToolCalls()) {
            toolCallDicts.add(Map.of(
                    "id", tc.getId(),
                    "type", "function",
                    "function", Map.of(
                            "name", tc.getName(),
                            "arguments", tc.getArguments()
                    )
            ));
        }
        msg.put("tool_calls", toolCallDicts);

        return msg;
    }

    /**
     * 结束会话。
     */
    private void finalizeSession(LocalDateTime sessionStart, int steps, String finalAnswer, String status) {
        if (getTraceLogger() != null) {
            long duration = ChronoUnit.SECONDS.between(sessionStart, LocalDateTime.now());
            getTraceLogger().logEvent("session_end", Map.of(
                    "duration", duration,
                    "total_steps", steps,
                    "final_answer", finalAnswer,
                    "status", status
            ));
            getTraceLogger().finalizeLog();
        }
    }

    /**
     * Finish 异常 — 用于跳出循环。
     */
    private static class FinishException extends RuntimeException {
        private final String answer;

        FinishException(String answer) {
            super("Finished: " + answer);
            this.answer = answer;
        }

        public String getAnswer() { return answer; }
    }
}
