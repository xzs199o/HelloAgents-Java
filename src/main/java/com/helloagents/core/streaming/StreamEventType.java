package com.helloagents.core.streaming;

/**
 * 流式事件类型枚举。
 * <p>
 * 对应 Python: {@code hello_agents/core/streaming.py StreamEventType}
 */
public enum StreamEventType {
    AGENT_START("agent_start"),
    AGENT_FINISH("agent_finish"),
    STEP_START("step_start"),
    STEP_FINISH("step_finish"),
    TOOL_CALL_START("tool_call_start"),
    TOOL_CALL_FINISH("tool_call_finish"),
    LLM_CHUNK("llm_chunk"),
    THINKING("thinking"),
    ERROR("error");

    private final String value;

    StreamEventType(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    public static StreamEventType fromValue(String value) {
        for (StreamEventType type : values()) {
            if (type.value.equals(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown StreamEventType: " + value);
    }
}
