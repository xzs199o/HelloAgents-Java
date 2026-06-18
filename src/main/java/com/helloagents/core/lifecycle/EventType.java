package com.helloagents.core.lifecycle;

/**
 * 生命周期事件类型枚举。
 * <p>
 * 对应 Python: {@code hello_agents/core/lifecycle.py EventType}
 */
public enum EventType {
    AGENT_START,
    AGENT_FINISH,
    AGENT_ERROR,
    STEP_START,
    STEP_FINISH,
    LLM_START,
    LLM_FINISH,
    LLM_CHUNK,
    TOOL_CALL,
    TOOL_RESULT,
    TOOL_ERROR,
    THINKING,
    REFLECTION,
    PLAN
}
