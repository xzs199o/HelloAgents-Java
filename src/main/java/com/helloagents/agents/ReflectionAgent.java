package com.helloagents.agents;

import com.helloagents.context.HistoryStore;
import com.helloagents.core.config.HelloAgentsConfig;
import com.helloagents.core.llm.HelloAgentsLLM;
import com.helloagents.core.llm.LLMResponse;
import com.helloagents.core.message.Message;
import com.helloagents.tools.ToolRegistry;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Reflection Agent — 自我反思与迭代优化的智能体。
 * <p>
 * 对应 Python: {@code hello_agents/agents/reflection_agent.py ReflectionAgent}
 * <p>
 * 这个 Agent 能够：
 * <ol>
 *   <li>执行初始任务</li>
 *   <li>对结果进行自我反思</li>
 *   <li>根据反思结果进行优化</li>
 *   <li>迭代改进直到满意</li>
 * </ol>
 * <p>
 * 特别适合代码生成、文档写作、分析报告等需要迭代优化的任务。
 */
public class ReflectionAgent extends Agent {

    public static final String DEFAULT_REFLECTION_SYSTEM_PROMPT = """
            你是一个具有自我反思能力的AI助手。你的工作流程是：
            1. 首先尝试完成用户的任务
            2. 然后反思你的回答，找出可能的问题或改进空间
            3. 根据反思结果优化你的回答
            4. 如果回答已经很好，在反思时回复"无需改进"

            请始终保持批判性思维，追求更高质量的输出。
            """;

    private final int maxIterations;
    private final boolean enableToolCalling;
    private final int maxToolIterations;

    /** 短期记忆 — 存储行动与反思轨迹 */
    private final List<Map<String, String>> records = new ArrayList<>();

    public ReflectionAgent(String name, HelloAgentsLLM llm) {
        this(name, llm, null, null, null, 3, true, 3);
    }

    public ReflectionAgent(String name, HelloAgentsLLM llm, String systemPrompt) {
        this(name, llm, systemPrompt, null, null, 3, true, 3);
    }

    public ReflectionAgent(String name, HelloAgentsLLM llm, String systemPrompt,
                           HelloAgentsConfig config, ToolRegistry toolRegistry,
                           int maxIterations, boolean enableToolCalling, int maxToolIterations) {
        super(name, llm, systemPrompt != null ? systemPrompt : DEFAULT_REFLECTION_SYSTEM_PROMPT,
                config, toolRegistry);
        this.maxIterations = maxIterations;
        this.enableToolCalling = enableToolCalling && toolRegistry != null;
        this.maxToolIterations = maxToolIterations;
    }

    /**
     * 完整构造器（含 HistoryStore，支持按 userId 隔离历史）。
     */
    public ReflectionAgent(String name, HelloAgentsLLM llm, String systemPrompt,
                           HelloAgentsConfig config, ToolRegistry toolRegistry,
                           int maxIterations, boolean enableToolCalling, int maxToolIterations,
                           HistoryStore historyStore) {
        super(name, llm, systemPrompt != null ? systemPrompt : DEFAULT_REFLECTION_SYSTEM_PROMPT,
                config, toolRegistry, historyStore);
        this.maxIterations = maxIterations;
        this.enableToolCalling = enableToolCalling && toolRegistry != null;
        this.maxToolIterations = maxToolIterations;
    }

    @Override
    public String run(String sessionId, String inputText) {
        LocalDateTime sessionStart = LocalDateTime.now();
        records.clear();

        System.out.println("🪞 Reflection Agent 开始处理: " + inputText);

        if (getTraceLogger() != null) {
            getTraceLogger().logEvent("session_start", Map.of(
                    "agent_name", getName(),
                    "agent_type", "ReflectionAgent",
                    "input", inputText
            ));
        }

        String currentAnswer = "";
        List<Map<String, Object>> toolSchemas = enableToolCalling ? buildToolSchemas() : List.of();

        for (int iteration = 1; iteration <= maxIterations; iteration++) {
            System.out.println("\n--- 迭代 " + iteration + "/" + maxIterations + " ---");

            if (getTraceLogger() != null) {
                getTraceLogger().logEvent("reflection_iteration", Map.of(
                        "iteration", iteration,
                        "max_iterations", maxIterations
                ), iteration);
            }

            // 阶段1：执行（生成或优化回答）
            currentAnswer = executePhase(inputText, currentAnswer, iteration, toolSchemas);
            records.add(Map.of("type", "execution", "content", currentAnswer));

            if (getTraceLogger() != null) {
                getTraceLogger().logEvent("execution_result", Map.of(
                        "iteration", iteration,
                        "answer", currentAnswer
                ), iteration);
            }

            // 阶段2：反思
            String reflection = reflectPhase(inputText, currentAnswer, iteration);

            if ("无需改进".equals(reflection) || reflection == null || reflection.isBlank()) {
                System.out.println("✅ 已无需改进，迭代完成。");
                addMessage(sessionId, Message.userMessage(inputText));
                addMessage(sessionId, Message.assistantMessage(currentAnswer));
                finalizeSession(sessionStart, iteration, currentAnswer, "success");
                return currentAnswer;
            }

            records.add(Map.of("type", "reflection", "content", reflection));

            if (getTraceLogger() != null) {
                getTraceLogger().logEvent("reflection_result", Map.of(
                        "iteration", iteration,
                        "reflection", reflection
                ), iteration);
            }
        }

        addMessage(sessionId, Message.userMessage(inputText));
        addMessage(sessionId, Message.assistantMessage(currentAnswer));
        finalizeSession(sessionStart, maxIterations, currentAnswer, "max_iterations");
        return currentAnswer;
    }

    /**
     * 执行阶段 — 生成或优化回答。
     */
    private String executePhase(String inputText, String previousAnswer,
                                int iteration, List<Map<String, Object>> toolSchemas) {
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", getSystemPrompt()));

        if (iteration == 1) {
            // 首次执行
            messages.add(Map.of("role", "user", "content",
                    "请完成以下任务：\n" + inputText));
        } else {
            // 根据反思结果优化
            String trajectory = getTrajectory();
            messages.add(Map.of("role", "user", "content",
                    "请根据以下历史记录改进你的回答。\n\n"
                            + "你的上一轮回答：\n" + previousAnswer + "\n\n"
                            + "评审反馈：\n" + trajectory + "\n\n"
                            + "请提供一个更好的版本。"));
        }

        if (enableToolCalling && !toolSchemas.isEmpty()) {
            var response = getLlm().invokeWithTools(messages, toolSchemas, "auto");
            return response.getContent() != null ? response.getContent() : "";
        } else {
            LLMResponse response = getLlm().invoke(messages);
            return response.getContent();
        }
    }

    /**
     * 反思阶段 — 对当前答案进行自我批评。
     */
    private String reflectPhase(String inputText, String currentAnswer, int iteration) {
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content",
                "你是一个严格的评审员。请分析以下回答的质量。\n"
                        + "如果回答已经很好，请回复'无需改进'。\n"
                        + "如果还有改进空间，请具体指出问题并提出改进建议。"));

        messages.add(Map.of("role", "user", "content",
                "原始任务：\n" + inputText + "\n\n"
                        + "当前回答：\n" + currentAnswer + "\n\n"
                        + "请提供详细的评审意见。"));

        LLMResponse response = getLlm().invoke(messages);
        String reflection = response.getContent();

        System.out.println("🪞 反思: " + (reflection.length() > 100
                ? reflection.substring(0, 100) + "..." : reflection));

        return reflection;
    }

    /**
     * 获取行动-反思轨迹。
     */
    private String getTrajectory() {
        StringBuilder sb = new StringBuilder();
        for (Map<String, String> record : records) {
            if ("execution".equals(record.get("type"))) {
                sb.append("--- 上一轮尝试 ---\n")
                        .append(record.get("content")).append("\n\n");
            } else if ("reflection".equals(record.get("type"))) {
                sb.append("--- 评审员反馈 ---\n")
                        .append(record.get("content")).append("\n\n");
            }
        }
        return sb.toString().strip();
    }

    private void finalizeSession(LocalDateTime sessionStart, int iterations,
                                  String finalAnswer, String status) {
        if (getTraceLogger() != null) {
            long duration = ChronoUnit.SECONDS.between(sessionStart, LocalDateTime.now());
            getTraceLogger().logEvent("session_end", Map.of(
                    "duration", duration,
                    "total_iterations", iterations,
                    "final_answer", finalAnswer,
                    "status", status
            ));
            getTraceLogger().finalizeLog();
        }
    }
}
