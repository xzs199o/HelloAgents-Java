package com.helloagents.core.message;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import lombok.Data;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 消息类 — 智能体间通信的载体。
 * <p>
 * 对应 Python: {@code hello_agents/core/message.py}
 * <p>
 * 支持角色：user, assistant, system, tool, summary
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class Message {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    /** 消息内容 */
    private String content;

    /** 角色：user, assistant, system, tool, summary */
    private String role;

    /** 时间戳 */
    private LocalDateTime timestamp;

    /** 元数据 */
    private Map<String, Object> metadata;

    /** 工具调用列表（仅 assistant 角色） */
    private java.util.List<Map<String, Object>> toolCalls;

    /** 工具调用 ID（仅 tool 角色） */
    private String toolCallId;

    public Message() {
    }

    public Message(String content, String role) {
        this.content = content;
        this.role = role;
        this.timestamp = LocalDateTime.now();
        this.metadata = new LinkedHashMap<>();
    }

    public Message(String content, String role, Map<String, Object> metadata) {
        this.content = content;
        this.role = role;
        this.timestamp = LocalDateTime.now();
        this.metadata = metadata != null ? metadata : new LinkedHashMap<>();
    }

    // ==================== 工厂方法 ====================

    public static Message userMessage(String content) {
        return new Message(content, "user");
    }

    public static Message systemMessage(String content) {
        return new Message(content, "system");
    }

    public static Message assistantMessage(String content) {
        return new Message(content, "assistant");
    }

    public static Message toolMessage(String content, String toolCallId) {
        Message msg = new Message(content, "tool");
        msg.setToolCallId(toolCallId);
        return msg;
    }

    public static Message summaryMessage(String content) {
        return new Message(content, "summary");
    }

    // ==================== 转换方法 ====================

    /**
     * 转换为 OpenAI API 格式的字典。
     */
    public Map<String, Object> toDict() {
        Map<String, Object> dict = new LinkedHashMap<>();
        dict.put("role", role);
        dict.put("content", content);

        if (toolCalls != null && !toolCalls.isEmpty()) {
            dict.put("tool_calls", toolCalls);
        }
        if (toolCallId != null) {
            dict.put("tool_call_id", toolCallId);
        }
        return dict;
    }

    /**
     * 格式化为文本（用于上下文构建）。
     */
    @JsonIgnore
    public String toText() {
        return "[" + role + "] " + content;
    }

    /**
     * 序列化为 JSON。
     */
    public String toJson() {
        try {
            return OBJECT_MAPPER.writeValueAsString(toDict());
        } catch (JsonProcessingException e) {
            return "{\"role\":\"" + role + "\",\"content\":\"" + content + "\"}";
        }
    }

    @Override
    public String toString() {
        return toText();
    }
}
