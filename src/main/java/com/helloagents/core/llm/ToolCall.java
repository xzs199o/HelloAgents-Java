package com.helloagents.core.llm;

import lombok.Data;

/**
 * 统一的工具调用对象。
 * <p>
 * 对应 Python: {@code hello_agents/core/llm_response.py ToolCall}
 */
@Data
public class ToolCall {

    private String id;
    private String name;
    private String arguments;

    public ToolCall() {
    }

    public ToolCall(String id, String name, String arguments) {
        this.id = id;
        this.name = name;
        this.arguments = arguments;
    }

    @Override
    public String toString() {
        return "ToolCall{id='" + id + "', name='" + name + "', arguments='" + arguments + "'}";
    }
}
