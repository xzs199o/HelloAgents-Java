package com.helloagents.controller;

import com.helloagents.agents.PlanSolveAgent;
import com.helloagents.agents.ReActAgent;
import com.helloagents.agents.ReflectionAgent;
import com.helloagents.agents.SimpleAgent;
import com.helloagents.core.config.HelloAgentsConfig;
import com.helloagents.core.llm.HelloAgentsLLM;
import com.helloagents.core.llm.LLMRegistry;
import com.helloagents.tools.ToolRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Agent REST API 控制器。
 * <p>
 * 提供 HTTP 接口来运行不同类型的 Agent。
 * <p>
 * 特性：
 * <ul>
 *   <li>注入单例 Agent Bean，历史按 sessionId 隔离</li>
 *   <li>支持 model 参数切换 LLM 提供商（可选）</li>
 *   <li>未指定 model 时使用默认模型</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/agents")
public class AgentController {

    @Autowired
    private SimpleAgent simpleAgent;
    @Autowired
    private ReActAgent reActAgent;
    @Autowired
    private ReflectionAgent reflectionAgent;
    @Autowired
    private PlanSolveAgent planSolveAgent;
    @Autowired
    private ToolRegistry toolRegistry;
    @Autowired
    private HelloAgentsConfig helloAgentsConfig;
    @Autowired
    private LLMRegistry llmRegistry;

    // ==================== 端点 ====================

    /**
     * 运行 Simple Agent（简单对话）。
     */
    @PostMapping("/simple")
    public Map<String, Object> runSimple(@RequestBody Map<String, Object> request) {
        String sessionId = parseSessionId(request.get("session_id"));
        String input = (String) request.getOrDefault("input", "");
        String model = (String) request.get("model");

        String result = resolveAgent(model, simpleAgent, "SimpleAgent",
                (name, llm) -> new SimpleAgent(name, llm, null, helloAgentsConfig,
                        toolRegistry, true, 3))
                .run(sessionId, input);

        return buildResponse(sessionId, result, "SimpleAgent", model);
    }

    /**
     * 运行 ReAct Agent（推理-行动循环）。
     */
    @PostMapping("/react")
    public Map<String, Object> runReAct(@RequestBody Map<String, Object> request) {
        String sessionId = parseSessionId(request.get("session_id"));
        String input = (String) request.getOrDefault("input", "");
        String model = (String) request.get("model");

        String result = resolveAgent(model, reActAgent, "ReActAgent",
                (name, llm) -> new ReActAgent(name, llm, null, helloAgentsConfig,
                        toolRegistry, 5))
                .run(sessionId, input);

        return buildResponse(sessionId, result, "ReActAgent", model);
    }

    /**
     * 运行 Reflection Agent（自我反思优化）。
     */
    @PostMapping("/reflection")
    public Map<String, Object> runReflection(@RequestBody Map<String, Object> request) {
        String sessionId = parseSessionId(request.get("session_id"));
        String input = (String) request.getOrDefault("input", "");
        String model = (String) request.get("model");

        String result = resolveAgent(model, reflectionAgent, "ReflectionAgent",
                (name, llm) -> new ReflectionAgent(name, llm, null, helloAgentsConfig,
                        toolRegistry, 3, true, 3))
                .run(sessionId, input);

        return buildResponse(sessionId, result, "ReflectionAgent", model);
    }

    /**
     * 运行 Plan & Solve Agent（规划-执行）。
     */
    @PostMapping("/plan")
    public Map<String, Object> runPlan(@RequestBody Map<String, Object> request) {
        String sessionId = parseSessionId(request.get("session_id"));
        String input = (String) request.getOrDefault("input", "");
        String model = (String) request.get("model");

        String result = resolveAgent(model, planSolveAgent, "PlanSolveAgent",
                (name, llm) -> new PlanSolveAgent(name, llm, null, helloAgentsConfig,
                        toolRegistry, true, 3))
                .run(sessionId, input);

        return buildResponse(sessionId, result, "PlanSolveAgent", model);
    }

    // ==================== 工具方法 ====================

    /**
     * 解析 sessionId，未提供时自动生成。
     */
    private String parseSessionId(Object sessionIdObj) {
        if (sessionIdObj != null && !sessionIdObj.toString().isBlank()) {
            return sessionIdObj.toString();
        }
        return UUID.randomUUID().toString().substring(0, 8);
    }

    /**
     * 根据 model 参数解析 Agent 实例。
     * <p>
     * 如果指定了 model 且不同于默认模型，则创建临时 Agent 实例；
     * 否则使用注入的单例 Bean。
     */
    private com.helloagents.agents.Agent resolveAgent(
            String modelName,
            com.helloagents.agents.Agent defaultAgent,
            String agentType,
            java.util.function.BiFunction<String, HelloAgentsLLM, com.helloagents.agents.Agent> agentFactory) {

        if (modelName == null || modelName.isBlank()) {
            return defaultAgent;
        }

        HelloAgentsLLM selectedLlm;
        try {
            selectedLlm = llmRegistry.get(modelName);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("不支持的模型: " + modelName
                    + "，可用: " + llmRegistry.getAll().keySet());
        }

        String instanceName = agentType.toLowerCase() + "-" + modelName;
        return agentFactory.apply(instanceName, selectedLlm);
    }

    private Map<String, Object> buildResponse(String sessionId, String output,
                                               String agentType, String model) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("session_id", sessionId);
        response.put("output", output);
        response.put("agent_type", agentType);
        if (model != null && !model.isBlank()) {
            response.put("model", model);
        }
        return response;
    }

    /**
     * 健康检查。
     */
    @GetMapping("/health")
    public Map<String, Object> health() {
        HelloAgentsLLM defaultLlm = llmRegistry.getDefault();
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("status", "UP");
        status.put("default_model", defaultLlm.getModel());
        status.put("default_base_url", defaultLlm.getBaseUrl());
        status.put("available_models", llmRegistry.getAll().keySet());
        status.put("tools", toolRegistry.listTools());
        return status;
    }
}
