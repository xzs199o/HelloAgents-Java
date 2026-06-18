package com.helloagents.core.llm;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 统一的工具调用响应对象。
 * <p>
 * 对应 Python: {@code hello_agents/core/llm_response.py LLMToolResponse}
 * <p>
 * 当 LLM 返回工具调用时使用此对象。
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class LLMToolResponse {

    /** 可选的文本内容 */
    private String content;

    /** 工具调用列表 */
    private List<ToolCall> toolCalls;

    /** 模型名称 */
    private String model;

    /** Token 使用统计 */
    private Map<String, Integer> usage;

    /** 调用耗时（毫秒） */
    private long latencyMs;

    public LLMToolResponse() {
        this.toolCalls = Collections.emptyList();
    }

    public LLMToolResponse(String content, List<ToolCall> toolCalls, String model,
                           Map<String, Integer> usage, long latencyMs) {
        this.content = content;
        this.toolCalls = toolCalls != null ? toolCalls : Collections.emptyList();
        this.model = model;
        this.usage = usage;
        this.latencyMs = latencyMs;
    }

    /**
     * 是否有工具调用。
     */
    public boolean hasToolCalls() {
        return toolCalls != null && !toolCalls.isEmpty();
    }

    @Override
    public String toString() {
        if (hasToolCalls()) {
            return "LLMToolResponse{toolCalls=" + toolCalls.size() + "}";
        }
        return content != null ? content : "";
    }
}
