package com.helloagents.core.streaming;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import lombok.Data;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 流式事件 — SSE (Server-Sent Events) 数据载体。
 * <p>
 * 对应 Python: {@code hello_agents/core/streaming.py StreamEvent}
 */
@Data
public class StreamEvent {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private final StreamEventType type;
    private final long timestamp;
    private final String agentName;
    private final Map<String, Object> data;

    public StreamEvent(StreamEventType type, String agentName, Map<String, Object> data) {
        this.type = type;
        this.timestamp = Instant.now().toEpochMilli();
        this.agentName = agentName;
        this.data = data != null ? data : new LinkedHashMap<>();
    }

    /**
     * 创建事件。
     */
    public static StreamEvent create(StreamEventType type, String agentName, Map<String, Object> data) {
        return new StreamEvent(type, agentName, data);
    }

    /**
     * 转换为 SSE 格式。
     * <p>
     * SSE 格式：
     * <pre>
     * event: &lt;event_type&gt;
     * data: &lt;json_data&gt;
     *
     * </pre>
     */
    public String toSse() {
        Map<String, Object> eventDict = new LinkedHashMap<>();
        eventDict.put("type", type.getValue());
        eventDict.put("timestamp", timestamp);
        eventDict.put("agent_name", agentName);
        eventDict.put("data", data);

        try {
            String jsonData = OBJECT_MAPPER.writeValueAsString(eventDict);
            return "event: " + type.getValue() + "\ndata: " + jsonData + "\n\n";
        } catch (JsonProcessingException e) {
            return "event: error\ndata: {}\n\n";
        }
    }

    /**
     * 转换为字典。
     */
    public Map<String, Object> toDict() {
        Map<String, Object> dict = new LinkedHashMap<>();
        dict.put("type", type.getValue());
        dict.put("timestamp", timestamp);
        dict.put("agent_name", agentName);
        dict.put("data", data);
        return dict;
    }

    // ==================== Getter ====================

    public StreamEventType getType() { return type; }
    public long getTimestamp() { return timestamp; }
    public String getAgentName() { return agentName; }
    public Map<String, Object> getData() { return data; }
}
