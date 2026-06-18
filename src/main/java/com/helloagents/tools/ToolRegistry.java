package com.helloagents.tools;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 工具函数接口 — 用于 {@link #registerFunction} 快捷注册。
 */
@FunctionalInterface
interface ToolFunction {
    ToolResponse run(Map<String, Object> parameters);
}

/**
 * 工具注册表 — HelloAgents 原生工具系统。
 * <p>
 * 对应 Python: {@code hello_agents/tools/registry.py ToolRegistry}
 * <p>
 * 提供工具的注册、管理和执行功能。
 */
public class ToolRegistry {

    private static final Logger log = LoggerFactory.getLogger(ToolRegistry.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final Map<String, Tool> tools = new ConcurrentHashMap<>();
    private final CircuitBreaker circuitBreaker;

    public ToolRegistry() {
        this(new CircuitBreaker());
    }

    public ToolRegistry(CircuitBreaker circuitBreaker) {
        this.circuitBreaker = circuitBreaker;
    }

    /**
     * 注册 Tool 对象。
     *
     * @param tool Tool 实例
     */
    public void registerTool(Tool tool) {
        registerTool(tool, true);
    }

    /**
     * 注册 Tool 对象。
     *
     * @param tool       Tool 实例
     * @param autoExpand 是否自动展开可展开的工具
     */
    public void registerTool(Tool tool, boolean autoExpand) {
        if (autoExpand && tool.isExpandable()) {
            List<Tool> expandedTools = tool.getExpandedTools();
            if (expandedTools != null && !expandedTools.isEmpty()) {
                for (Tool subTool : expandedTools) {
                    if (tools.containsKey(subTool.getName())) {
                        log.warn("⚠️ 警告：工具 '{}' 已存在，将被覆盖。", subTool.getName());
                    }
                    tools.put(subTool.getName(), subTool);
                }
                log.info("✅ 工具 '{}' 已展开为 {} 个独立工具", tool.getName(), expandedTools.size());
                return;
            }
        }

        if (tools.containsKey(tool.getName())) {
            log.warn("⚠️ 警告：工具 '{}' 已存在，将被覆盖。", tool.getName());
        }
        tools.put(tool.getName(), tool);
        log.info("✅ 工具 '{}' 已注册。", tool.getName());
    }

    /**
     * 快捷注册 — 通过函数式接口注册工具（无参数定义）。
     * <p>
     * 适用于无需参数或参数从 {@code "input"} 字段传入的简单工具。
     *
     * <pre>{@code
     * registry.registerFunction("hello", "打招呼", params -> {
     *     String name = (String) params.getOrDefault("input", "World");
     *     return ToolResponse.success("Hello, " + name + "!");
     * });
     * }</pre>
     *
     * @param name        工具名称
     * @param description 工具描述
     * @param function    工具执行函数
     */
    public void registerFunction(String name, String description, ToolFunction function) {
        registerFunction(name, description, function, List.of());
    }

    /**
     * 快捷注册 — 通过函数式接口注册工具（带参数定义）。
     * <p>
     * 适用于需要明确参数声明的工具，参数会自动生成 OpenAI Function Calling schema。
     *
     * <pre>{@code
     * registry.registerFunction("add", "两数相加", params -> {
     *     int a = ((Number) params.get("a")).intValue();
     *     int b = ((Number) params.get("b")).intValue();
     *     return ToolResponse.success("结果: " + (a + b));
     * }, List.of(
     *     new ToolParameter("a", "number", "第一个加数", true),
     *     new ToolParameter("b", "number", "第二个加数", true)
     * ));
     * }</pre>
     *
     * @param name        工具名称
     * @param description 工具描述
     * @param function    工具执行函数
     * @param parameters  工具参数定义列表
     */
    public void registerFunction(String name, String description,
                                  ToolFunction function, List<ToolParameter> parameters) {
        registerTool(new Tool(name, description) {
            @Override
            public ToolResponse run(Map<String, Object> params) {
                return function.run(params);
            }

            @Override
            public List<ToolParameter> getParameters() {
                return parameters;
            }
        });
    }

    /**
     * 注销工具。
     */
    public void unregister(String name) {
        if (tools.remove(name) != null) {
            log.info("🗑️ 工具 '{}' 已注销。", name);
        } else {
            log.warn("⚠️ 工具 '{}' 不存在。", name);
        }
    }

    /**
     * 获取 Tool 对象。
     */
    public Tool getTool(String name) {
        return tools.get(name);
    }

    /**
     * 执行工具，返回 ToolResponse 对象（带熔断器保护）。
     *
     * @param name      工具名称
     * @param inputText 输入参数（JSON 字符串）
     * @return 标准化的工具响应对象
     */
    public ToolResponse executeTool(String name, String inputText) {
        // 检查熔断器
        if (circuitBreaker.isOpen(name)) {
            Map<String, Object> status = circuitBreaker.getStatus(name);
            return ToolResponse.error(
                    ToolErrorCode.CIRCUIT_OPEN,
                    "工具 '" + name + "' 当前被禁用，由于连续失败。"
                            + status.get("recover_in_seconds") + " 秒后可用。",
                    null,
                    Map.of("tool_name", name, "circuit_status", status)
            );
        }

        // 查找工具
        Tool tool = tools.get(name);
        if (tool == null) {
            ToolResponse response = ToolResponse.error(
                    ToolErrorCode.NOT_FOUND,
                    "未找到名为 '" + name + "' 的工具",
                    null,
                    Map.of("tool_name", name)
            );
            circuitBreaker.recordResult(name, response);
            return response;
        }

        // 解析参数
        Map<String, Object> parameters;
        try {
            parameters = OBJECT_MAPPER.readValue(inputText, Map.class);
        } catch (JsonProcessingException e) {
            // 如果不是 JSON，作为普通字符串处理
            parameters = Map.of("input", inputText);
        }

        // 执行工具
        long startTime = System.currentTimeMillis();
        ToolResponse response;

        try {
            response = tool.run(parameters);
        } catch (Exception e) {
            response = ToolResponse.error(
                    ToolErrorCode.EXECUTION_ERROR,
                    "执行工具 '" + name + "' 时发生异常: " + e.getMessage(),
                    Map.of("time_ms", System.currentTimeMillis() - startTime),
                    Map.of("tool_name", name, "input", inputText)
            );
        }

        // 添加时间统计
        long elapsedMs = System.currentTimeMillis() - startTime;
        if (response.getStats() == null) {
            Map<String, Object> stats = new LinkedHashMap<>();
            stats.put("time_ms", elapsedMs);
            // Use reflection-like approach since stats is package-private setter
        }

        // 添加上下文
        if (response.getContext() == null) {
            Map<String, Object> ctx = new LinkedHashMap<>();
            ctx.put("params_input", parameters);
            ctx.put("tool_name", name);
        }

        // 记录熔断器结果
        circuitBreaker.recordResult(name, response);

        return response;
    }

    /**
     * 执行工具（Map 参数版本）。
     */
    public ToolResponse executeTool(String name, Map<String, Object> parameters) {
        try {
            String json = OBJECT_MAPPER.writeValueAsString(parameters);
            return executeTool(name, json);
        } catch (JsonProcessingException e) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "参数序列化失败: " + e.getMessage());
        }
    }

    /**
     * 获取所有可用工具的格式化描述字符串。
     */
    public String getToolsDescription() {
        List<String> descriptions = new ArrayList<>();
        for (Tool tool : tools.values()) {
            descriptions.add("- " + tool.getName() + ": " + tool.getDescription());
        }
        return descriptions.isEmpty() ? "暂无可用工具" : String.join("\n", descriptions);
    }

    /**
     * 列出所有工具名称。
     */
    public List<String> listTools() {
        return new ArrayList<>(tools.keySet());
    }

    /**
     * 获取所有 Tool 对象。
     */
    public List<Tool> getAllTools() {
        return new ArrayList<>(tools.values());
    }

    /**
     * 获取所有工具的 OpenAI schema。
     */
    public List<Map<String, Object>> getAllToolSchemas() {
        List<Map<String, Object>> schemas = new ArrayList<>();
        for (Tool tool : tools.values()) {
            schemas.add(tool.toOpenAISchema());
        }
        return schemas;
    }

    /**
     * 清空所有工具。
     */
    public void clear() {
        tools.clear();
        log.info("🧹 所有工具已清空。");
    }

    /**
     * 获取熔断器。
     */
    public CircuitBreaker getCircuitBreaker() {
        return circuitBreaker;
    }
}
