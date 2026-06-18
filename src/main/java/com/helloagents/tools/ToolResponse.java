package com.helloagents.tools;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工具响应 — 标准化的工具响应格式。
 * <p>
 * 对应 Python: {@code hello_agents/tools/response.py ToolResponse}
 * <p>
 * 包含结构化的状态、数据和错误信息，是工具与 Agent 之间的统一通信协议。
 */
@Data
public class ToolResponse {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /** 执行状态 */
    private final ToolStatus status;

    /** 给 LLM 阅读的格式化文本 */
    private final String text;

    /** 结构化数据载荷 */
    private final Map<String, Object> data;

    /** 错误信息（仅 status=ERROR 时） */
    private final Map<String, String> errorInfo;

    /** 运行统计（时间、token 等） */
    private Map<String, Object> stats;

    /** 上下文信息（参数、环境等） */
    private Map<String, Object> context;

    private ToolResponse(ToolStatus status, String text, Map<String, Object> data,
                         Map<String, String> errorInfo, Map<String, Object> stats,
                         Map<String, Object> context) {
        this.status = status;
        this.text = text;
        this.data = data != null ? data : new LinkedHashMap<>();
        this.errorInfo = errorInfo;
        this.stats = stats;
        this.context = context;
    }

    // ==================== 工厂方法 ====================

    /**
     * 创建成功响应。
     *
     * @param text 给 LLM 阅读的文本
     * @return 成功响应
     */
    public static ToolResponse success(String text) {
        return new ToolResponse(ToolStatus.SUCCESS, text, new LinkedHashMap<>(), null, null, null);
    }

    /**
     * 创建成功响应（带数据）。
     *
     * @param text 给 LLM 阅读的文本
     * @param data 结构化数据
     * @return 成功响应
     */
    public static ToolResponse success(String text, Map<String, Object> data) {
        return new ToolResponse(ToolStatus.SUCCESS, text, data, null, null, null);
    }

    /**
     * 创建成功响应（带数据、统计和上下文）。
     */
    public static ToolResponse success(String text, Map<String, Object> data,
                                        Map<String, Object> stats, Map<String, Object> context) {
        return new ToolResponse(ToolStatus.SUCCESS, text, data, null, stats, context);
    }

    /**
     * 创建部分成功响应。
     */
    public static ToolResponse partial(String text) {
        return new ToolResponse(ToolStatus.PARTIAL, text, new LinkedHashMap<>(), null, null, null);
    }

    /**
     * 创建部分成功响应（带数据）。
     */
    public static ToolResponse partial(String text, Map<String, Object> data) {
        return new ToolResponse(ToolStatus.PARTIAL, text, data, null, null, null);
    }

    /**
     * 创建错误响应。
     *
     * @param code    错误码（来自 ToolErrorCode）
     * @param message 错误消息
     * @return 错误响应
     */
    public static ToolResponse error(String code, String message) {
        Map<String, String> errorInfo = new LinkedHashMap<>();
        errorInfo.put("code", code);
        errorInfo.put("message", message);
        return new ToolResponse(ToolStatus.ERROR, message, new LinkedHashMap<>(), errorInfo, null, null);
    }

    /**
     * 创建错误响应（带统计和上下文）。
     */
    public static ToolResponse error(String code, String message,
                                      Map<String, Object> stats, Map<String, Object> context) {
        Map<String, String> errorInfo = new LinkedHashMap<>();
        errorInfo.put("code", code);
        errorInfo.put("message", message);
        return new ToolResponse(ToolStatus.ERROR, message, new LinkedHashMap<>(), errorInfo, stats, context);
    }

    // ==================== 便捷方法 ====================

    /**
     * 是否为成功状态。
     */
    public boolean isSuccess() {
        return status == ToolStatus.SUCCESS;
    }

    /**
     * 是否为错误状态。
     */
    public boolean isError() {
        return status == ToolStatus.ERROR;
    }

    /**
     * 是否为部分成功状态。
     */
    public boolean isPartial() {
        return status == ToolStatus.PARTIAL;
    }

    // ==================== 序列化 ====================

    /**
     * 转换为字典。
     */
    public Map<String, Object> toDict() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", status.getValue());
        result.put("text", text);
        result.put("data", data);
        if (errorInfo != null) result.put("error", errorInfo);
        if (stats != null) result.put("stats", stats);
        if (context != null) result.put("context", context);
        return result;
    }

    /**
     * 转换为 JSON 字符串。
     */
    public String toJson() {
        try {
            return OBJECT_MAPPER.writeValueAsString(toDict());
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }

    // ==================== Getter ====================

    void setStats(Map<String, Object> stats) { this.stats = stats; }
    void setContext(Map<String, Object> context) { this.context = context; }

    @Override
    public String toString() {
        return text;
    }
}
