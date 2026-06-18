package com.helloagents.core.llm;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 流式调用的统计信息。
 * <p>
 * 对应 Python: {@code hello_agents/core/llm_response.py StreamStats}
 * <p>
 * 在流式调用结束后可通过 {@link HelloAgentsLLM#getLastCallStats()} 获取。
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class StreamStats {

    /** 实际使用的模型名称 */
    private String model;

    /** Token 使用统计 */
    private Map<String, Integer> usage;

    /** 调用耗时（毫秒） */
    private long latencyMs;

    /** 推理过程（仅 thinking model） */
    private String reasoningContent;

    public StreamStats() {
    }

    public StreamStats(String model, Map<String, Integer> usage, long latencyMs) {
        this.model = model;
        this.usage = usage;
        this.latencyMs = latencyMs;
    }

    public StreamStats(String model, Map<String, Integer> usage, long latencyMs, String reasoningContent) {
        this.model = model;
        this.usage = usage;
        this.latencyMs = latencyMs;
        this.reasoningContent = reasoningContent;
    }

    /**
     * 转换为字典格式。
     */
    public Map<String, Object> toDict() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("model", model);
        result.put("usage", usage);
        result.put("latency_ms", latencyMs);
        if (reasoningContent != null) {
            result.put("reasoning_content", reasoningContent);
        }
        return result;
    }

}
