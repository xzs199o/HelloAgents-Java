package com.helloagents.core.lifecycle;

import lombok.Data;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Agent 生命周期事件。
 * <p>
 * 对应 Python: {@code hello_agents/core/lifecycle.py AgentEvent}
 */
@Data
public class AgentEvent {

    private final EventType type;
    private final long timestamp;
    private final String agentName;
    private final Map<String, Object> data;

    public AgentEvent(EventType type, String agentName, Map<String, Object> data) {
        this.type = type;
        this.timestamp = Instant.now().toEpochMilli();
        this.agentName = agentName;
        this.data = data != null ? data : new LinkedHashMap<>();
    }

    /**
     * 创建事件。
     */
    public static AgentEvent create(EventType type, String agentName, Map<String, Object> data) {
        return new AgentEvent(type, agentName, data);
    }
    public long getTimestamp() { return timestamp; }
    public String getAgentName() { return agentName; }
    public Map<String, Object> getData() { return data; }
}

/**
 * 生命周期钩子函数接口。
 * <p>
 * 对应 Python: {@code LifecycleHook}
 */
@FunctionalInterface
interface LifecycleHook {
    void onEvent(AgentEvent event);
}
