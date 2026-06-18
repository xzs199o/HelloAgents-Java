package com.helloagents.agents.factory;

import com.helloagents.agents.*;
import com.helloagents.core.config.HelloAgentsConfig;
import com.helloagents.core.llm.HelloAgentsLLM;
import com.helloagents.tools.ToolRegistry;

/**
 * Agent 工厂 — 用于创建不同类型的 Agent 实例。
 * <p>
 * 对应 Python: {@code hello_agents/agents/factory.py}
 */
public class AgentFactory {

    private AgentFactory() {}

    /**
     * 创建 Agent 实例。
     *
     * @param agentType    Agent 类型
     * @param name         Agent 名称
     * @param llm          LLM 实例
     * @param toolRegistry 工具注册表（可选）
     * @param config       配置（可选）
     * @param systemPrompt 系统提示词（可选）
     * @return Agent 实例
     * @throws IllegalArgumentException 不支持的 agentType
     */
    public static Agent createAgent(
            String agentType,
            String name,
            HelloAgentsLLM llm,
            ToolRegistry toolRegistry,
            HelloAgentsConfig config,
            String systemPrompt) {

        return switch (agentType.toLowerCase()) {
            case "react" -> new ReActAgent(name, llm, systemPrompt, config, toolRegistry, 5);
            case "reflection" -> new ReflectionAgent(name, llm, systemPrompt, config, toolRegistry, 3, true, 3);
            case "plan", "plansolve" -> new PlanSolveAgent(name, llm, systemPrompt, config, toolRegistry, true, 3);
            case "simple" -> new SimpleAgent(name, llm, systemPrompt, config, toolRegistry, true, 3);
            default -> throw new IllegalArgumentException(
                    "不支持的 agentType: " + agentType + "。支持的类型: react, reflection, plan, simple");
        };
    }

    /**
     * 创建 Agent 实例（简化版本）。
     */
    public static Agent createAgent(String agentType, String name, HelloAgentsLLM llm) {
        return createAgent(agentType, name, llm, null, null, null);
    }
}
