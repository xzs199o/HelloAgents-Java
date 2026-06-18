package com.helloagents.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具接口 — 所有工具的基类。
 * <p>
 * 对应 Python: {@code hello_agents/tools/base.py Tool}
 * <p>
 * 支持两种模式：
 * <ol>
 *   <li>普通模式：工具作为单一实体使用</li>
 *   <li>可展开模式：工具可以展开为多个独立的子工具</li>
 * </ol>
 */
@Getter
public abstract class Tool {

    protected static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final String name;
    private final String description;
    private final boolean expandable;

    protected Tool(String name, String description) {
        this(name, description, false);
    }

    protected Tool(String name, String description, boolean expandable) {
        this.name = name;
        this.description = description;
        this.expandable = expandable;
    }

    /**
     * 执行工具逻辑。
     *
     * @param parameters 工具参数字典
     * @return 标准化的工具响应对象
     */
    public abstract ToolResponse run(Map<String, Object> parameters);

    /**
     * 获取工具参数定义。
     *
     * @return 参数列表
     */
    public abstract List<ToolParameter> getParameters();

    /**
     * 可展开的子工具列表（仅当 expandable=true 时有效）。
     */
    public List<Tool> getExpandedTools() {
        return null;
    }

    /**
     * 将工具转换为 OpenAI Function Calling schema。
     */
    public Map<String, Object> toOpenAISchema() {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "function");

        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", name);
        function.put("description", description);

        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("type", "object");

        Map<String, Object> properties = new LinkedHashMap<>();
        List<String> required = new java.util.ArrayList<>();

        for (ToolParameter param : getParameters()) {
            Map<String, Object> prop = new LinkedHashMap<>();
            prop.put("type", param.getType());
            prop.put("description", param.getDescription());

            if (param.getDefaultValue() != null) {
                prop.put("default", param.getDefaultValue());
            }

            properties.put(param.getName(), prop);
            if (param.isRequired()) {
                required.add(param.getName());
            }
        }

        parameters.put("properties", properties);
        if (!required.isEmpty()) {
            parameters.put("required", required);
        }

        function.put("parameters", parameters);
        schema.put("function", function);

        return schema;
    }

    // ==================== Getter ====================

    public String getName() { return name; }
    public String getDescription() { return description; }
    public boolean isExpandable() { return expandable; }
}
