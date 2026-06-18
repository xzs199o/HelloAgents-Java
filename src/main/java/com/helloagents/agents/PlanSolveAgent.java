package com.helloagents.agents;

import com.helloagents.context.HistoryStore;
import com.helloagents.core.config.HelloAgentsConfig;
import com.helloagents.core.llm.HelloAgentsLLM;
import com.helloagents.core.llm.LLMResponse;
import com.helloagents.core.llm.LLMToolResponse;
import com.helloagents.core.message.Message;
import com.helloagents.tools.ToolRegistry;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Plan and Solve Agent — 分解规划与逐步执行的智能体。
 * <p>
 * 对应 Python: {@code hello_agents/agents/plan_solve_agent.py PlanSolveAgent}
 * <p>
 * 两阶段架构：
 * <ol>
 *   <li>Planner（规划器）：将复杂问题分解为简单步骤</li>
 *   <li>Executor（执行器）：按计划逐步执行</li>
 * </ol>
 */
public class PlanSolveAgent extends Agent {

    public static final String DEFAULT_PLANNER_PROMPT = """
            你是一个顶级的AI规划专家。你的任务是将用户提出的复杂问题分解成一个由多个简单步骤组成的行动计划。
            请确保计划中的每个步骤都是一个独立的、可执行的子任务，并且严格按照逻辑顺序排列。
            """;

    public static final String DEFAULT_EXECUTOR_PROMPT = """
            你是一个按计划执行的AI助手。你将按照给定的计划逐步完成任务。
            在每个步骤中，你需要：
            1. 理解当前步骤的目标
            2. 执行必要的操作
            3. 记录执行结果
            """;

    private final boolean enableToolCalling;
    private final int maxToolIterations;

    public PlanSolveAgent(String name, HelloAgentsLLM llm) {
        this(name, llm, null, null, null, true, 3);
    }

    public PlanSolveAgent(String name, HelloAgentsLLM llm, String systemPrompt) {
        this(name, llm, systemPrompt, null, null, true, 3);
    }

    public PlanSolveAgent(String name, HelloAgentsLLM llm, String systemPrompt,
                          HelloAgentsConfig config, ToolRegistry toolRegistry,
                          boolean enableToolCalling, int maxToolIterations) {
        super(name, llm, systemPrompt != null ? systemPrompt : DEFAULT_EXECUTOR_PROMPT,
                config, toolRegistry);
        this.enableToolCalling = enableToolCalling && toolRegistry != null;
        this.maxToolIterations = maxToolIterations;
    }

    /**
     * 完整构造器（含 HistoryStore，支持按 userId 隔离历史）。
     */
    public PlanSolveAgent(String name, HelloAgentsLLM llm, String systemPrompt,
                          HelloAgentsConfig config, ToolRegistry toolRegistry,
                          boolean enableToolCalling, int maxToolIterations,
                          HistoryStore historyStore) {
        super(name, llm, systemPrompt != null ? systemPrompt : DEFAULT_EXECUTOR_PROMPT,
                config, toolRegistry, historyStore);
        this.enableToolCalling = enableToolCalling && toolRegistry != null;
        this.maxToolIterations = maxToolIterations;
    }

    @Override
    public String run(String sessionId, String inputText) {
        LocalDateTime sessionStart = LocalDateTime.now();

        System.out.println("📋 Plan & Solve Agent 开始处理: " + inputText);

        if (getTraceLogger() != null) {
            getTraceLogger().logEvent("session_start", Map.of(
                    "agent_name", getName(),
                    "agent_type", "PlanSolveAgent",
                    "input", inputText
            ));
        }

        // 阶段1：规划
        List<String> plan = generatePlan(inputText);

        if (getTraceLogger() != null) {
            getTraceLogger().logEvent("plan_generated", Map.of(
                    "plan", plan,
                    "steps", plan.size()
            ));
        }

        // 阶段2：执行
        String result = executePlan(plan, inputText);

        addMessage(sessionId, Message.userMessage(inputText));
        addMessage(sessionId, Message.assistantMessage(result));

        if (getTraceLogger() != null) {
            long duration = ChronoUnit.SECONDS.between(sessionStart, LocalDateTime.now());
            getTraceLogger().logEvent("session_end", Map.of(
                    "duration", duration,
                    "plan_steps", plan.size(),
                    "final_answer", result,
                    "status", "success"
            ));
            getTraceLogger().finalizeLog();
        }

        return result;
    }

    /**
     * 生成执行计划（使用 Function Calling 确保结构化输出）。
     */
    private List<String> generatePlan(String question) {
        System.out.println("--- 正在生成计划 ---");

        List<Map<String, Object>> planTool = List.of(Map.of(
                "type", "function",
                "function", Map.of(
                        "name", "generate_plan",
                        "description", "生成解决问题的分步计划",
                        "parameters", Map.of(
                                "type", "object",
                                "properties", Map.of(
                                        "steps", Map.of(
                                                "type", "array",
                                                "items", Map.of("type", "string"),
                                                "description", "按顺序排列的执行步骤列表"
                                        )
                                ),
                                "required", List.of("steps")
                        )
                )
        ));

        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", DEFAULT_PLANNER_PROMPT));
        messages.add(Map.of("role", "user", "content",
                "请为以下问题生成详细的执行计划：\n\n" + question));

        try {
            LLMToolResponse response = getLlm().invokeWithTools(
                    messages, planTool,
                    Map.of("type", "function", "function", Map.of("name", "generate_plan"))
            );

            if (response.hasToolCalls()) {
                var toolCall = response.getToolCalls().getFirst();
                String arguments = toolCall.getArguments();

                @SuppressWarnings("unchecked")
                Map<String, Object> args = new com.fasterxml.jackson.databind.ObjectMapper()
                        .readValue(arguments, Map.class);

                @SuppressWarnings("unchecked")
                List<String> plan = (List<String>) args.get("steps");

                System.out.println("✅ 计划已生成:");
                for (int i = 0; i < plan.size(); i++) {
                    System.out.println("  " + (i + 1) + ". " + plan.get(i));
                }

                return plan;
            }

            System.out.println("❌ 模型未返回计划工具调用");
            return List.of("直接回答问题: " + question);

        } catch (Exception e) {
            System.out.println("❌ 生成计划时发生错误: " + e.getMessage());
            return List.of("直接回答问题: " + question);
        }
    }

    /**
     * 按计划逐步执行。
     */
    private String executePlan(List<String> plan, String originalQuestion) {
        System.out.println("\n--- 开始执行计划 ---");

        StringBuilder resultBuilder = new StringBuilder();
        List<Map<String, Object>> toolSchemas = enableToolCalling ? buildToolSchemas() : List.of();

        for (int stepIndex = 0; stepIndex < plan.size(); stepIndex++) {
            String step = plan.get(stepIndex);
            System.out.println("\n📝 执行步骤 " + (stepIndex + 1) + "/" + plan.size() + ": " + step);

if (getTraceLogger() != null) {
                    getTraceLogger().logEvent("step_execution", Map.of(
                        "step_index", stepIndex,
                        "step_content", step
                ), stepIndex + 1);
            }

            List<Map<String, Object>> messages = new ArrayList<>();
            messages.add(Map.of("role", "system", "content", getSystemPrompt()));
            messages.add(Map.of("role", "user", "content",
                    "原始问题: " + originalQuestion + "\n\n"
                            + "整体计划: " + String.join("\n", plan) + "\n\n"
                            + "当前步骤 (" + (stepIndex + 1) + "/" + plan.size() + "): " + step + "\n\n"
                            + "请执行此步骤并记录结果。"));

            String stepResult;
            try {
                if (enableToolCalling && !toolSchemas.isEmpty()) {
                    var response = getLlm().invokeWithTools(messages, toolSchemas, "auto");
                    stepResult = response.getContent() != null ? response.getContent() : "";
                } else {
                    LLMResponse response = getLlm().invoke(messages);
                    stepResult = response.getContent();
                }

                resultBuilder.append("步骤 ").append(stepIndex + 1).append(": ")
                        .append(step).append("\n")
                        .append("结果: ").append(stepResult).append("\n\n");

                System.out.println("✅ 步骤完成");

                if (getTraceLogger() != null) {
                    getTraceLogger().logEvent("step_result", Map.of(
                            "step_index", stepIndex,
                            "result", stepResult
                    ), stepIndex + 1);
                }

            } catch (Exception e) {
                System.out.println("❌ 步骤执行失败: " + e.getMessage());
                resultBuilder.append("步骤 ").append(stepIndex + 1).append(": ")
                        .append(step).append("\n")
                        .append("错误: ").append(e.getMessage()).append("\n\n");
            }
        }

        return resultBuilder.toString();
    }
}
