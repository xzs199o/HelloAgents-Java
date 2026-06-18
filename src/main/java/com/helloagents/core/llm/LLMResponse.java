package com.helloagents.core.llm;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 统一的 LLM 响应对象（非流式调用）。
 * <p>
 * 对应 Python: {@code hello_agents/core/llm_response.py LLMResponse}
 * <p>
 * 包含响应内容、推理过程（thinking model）、token 使用统计、耗时等信息。
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class LLMResponse {

    /** 回复内容 */
    private String content;

    /** 实际使用的模型名称 */
    private String model;

    /** Token 使用统计 */
    private Map<String, Integer> usage;

    /** 调用耗时（毫秒） */
    private long latencyMs;

    /** 推理过程（仅 thinking model 如 o1、deepseek-reasoner 有此字段） */
    private String reasoningContent;

    public LLMResponse() {
    }

    public LLMResponse(String content, String model, Map<String, Integer> usage, long latencyMs) {
        this.content = content;
        this.model = model;
        this.usage = usage;
        this.latencyMs = latencyMs;
    }

    public LLMResponse(String content, String model, Map<String, Integer> usage, long latencyMs, String reasoningContent) {
        this.content = content;
        this.model = model;
        this.usage = usage;
        this.latencyMs = latencyMs;
        this.reasoningContent = reasoningContent;
    }

    // ==================== 便捷方法 ====================

    public int getTotalTokens() {
        return usage != null ? usage.getOrDefault("total_tokens", 0) : 0;
    }

    public int getPromptTokens() {
        return usage != null ? usage.getOrDefault("prompt_tokens", 0) : 0;
    }

    public int getCompletionTokens() {
        return usage != null ? usage.getOrDefault("completion_tokens", 0) : 0;
    }

    /**
     * 转换为字典格式，方便日志记录。
     */
    public Map<String, Object> toDict() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("content", content);
        result.put("model", model);
        result.put("usage", usage);
        result.put("latency_ms", latencyMs);
        if (reasoningContent != null) {
            result.put("reasoning_content", reasoningContent);
        }
        return result;
    }

    @Override
    public String toString() {
        return content;
    }
}
