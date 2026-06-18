package com.helloagents.tools;

import lombok.Data;

/**
 * 工具参数定义。
 * <p>
 * 对应 Python: {@code hello_agents/tools/base.py ToolParameter}
 */
@Data
public class ToolParameter {

    private final String name;
    private final String type;
    private final String description;
    private final boolean required;
    private final Object defaultValue;

    public ToolParameter(String name, String type, String description) {
        this(name, type, description, true, null);
    }

    public ToolParameter(String name, String type, String description, boolean required) {
        this(name, type, description, required, null);
    }

    public ToolParameter(String name, String type, String description, boolean required, Object defaultValue) {
        this.name = name;
        this.type = type;
        this.description = description;
        this.required = required;
        this.defaultValue = defaultValue;
    }
}
