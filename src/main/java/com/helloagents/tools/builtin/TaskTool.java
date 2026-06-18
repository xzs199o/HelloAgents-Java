package com.helloagents.tools.builtin;

import com.helloagents.core.llm.HelloAgentsLLM;
import com.helloagents.tools.*;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 子代理任务工具 — 启动隔离子代理执行复杂任务。
 * <p>
 * 对应 Python: {@code hello_agents/tools/builtin/task_tool.py TaskTool}
 * <p>
 * 主 Agent 可以委托子 Agent 执行独立任务，结果汇总返回。
 */
public class TaskTool extends Tool {

    private final Function<String, Tool> agentFactory;
    private final ToolRegistry toolRegistry;

    /**
     * @param agentFactory  创建子 Agent 的工厂函数
     * @param toolRegistry  子 Agent 可用的工具注册表
     */
    public TaskTool(Function<String, Tool> agentFactory, ToolRegistry toolRegistry) {
        super("task", "启动一个新的子任务来处理复杂问题。子任务有独立的上下文和工具集。",
                false);
        this.agentFactory = agentFactory;
        this.toolRegistry = toolRegistry;
    }

    @Override
    public ToolResponse run(Map<String, Object> parameters) {
        String task = String.valueOf(parameters.getOrDefault("task",
                parameters.getOrDefault("input", "")));

        if (task == null || task.isBlank() || "null".equals(task)) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "任务描述不能为空");
        }

        System.out.println("🔄 启动子任务: " + task);

        try {
            // 简化实现：直接返回任务接收确认
            // 完整实现需要创建新的 Agent 实例并执行
            return ToolResponse.success(
                    "子任务已接收: " + task + "\n（子代理执行结果将在后续版本中实现完整异步支持）",
                    Map.of("task", task, "status", "accepted")
            );
        } catch (Exception e) {
            return ToolResponse.error(
                    ToolErrorCode.EXECUTION_ERROR,
                    "子任务执行失败: " + e.getMessage()
            );
        }
    }

    @Override
    public List<ToolParameter> getParameters() {
        return List.of(
                new ToolParameter("task", "string", "要执行的子任务描述", true),
                new ToolParameter("tool_filter", "string", "子任务可用的工具过滤策略（readonly/full/custom）", false)
        );
    }
}
