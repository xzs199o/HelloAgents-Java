package com.helloagents.core.llm.adapter;

import com.helloagents.core.llm.LLMResponse;
import com.helloagents.core.llm.LLMToolResponse;
import lombok.Getter;

import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * LLM 适配器基类 — 统一不同 LLM 提供商的接口。
 * <p>
 * 对应 Python: {@code hello_agents/core/llm_adapters.py BaseLLMAdapter}
 * <p>
 * 支持三种调用模式：
 * <ul>
 *   <li>{@link #invoke(List, Map)} — 非流式调用</li>
 *   <li>{@link #streamInvoke(List, Map)} — 流式调用</li>
 *   <li>{@link #invokeWithTools(List, List, Object, Map)} — 工具调用 (Function Calling)</li>
 * </ul>
 */
@Getter
public abstract class BaseLLMAdapter {

    protected final String apiKey;
    protected final String baseUrl;
    protected final int timeout;
    protected final String model;

    protected BaseLLMAdapter(String apiKey, String baseUrl, int timeout, String model) {
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
        this.timeout = timeout;
        this.model = model;
    }

    /**
     * 非流式调用 LLM。
     *
     * @param messages 消息列表
     * @param kwargs   额外参数（temperature, max_tokens 等）
     * @return LLM 响应
     */
    public abstract LLMResponse invoke(List<Map<String, Object>> messages, Map<String, Object> kwargs);

    /**
     * 流式调用 LLM。
     *
     * @param messages 消息列表
     * @param kwargs   额外参数
     * @return 流式响应文本片段迭代器
     */
    public abstract Iterator<String> streamInvoke(List<Map<String, Object>> messages, Map<String, Object> kwargs);

    /**
     * 工具调用（Function Calling）。
     *
     * @param messages    消息列表
     * @param tools       工具 schema 列表
     * @param toolChoice  工具选择策略
     * @param kwargs      额外参数
     * @return 工具调用响应
     */
    public abstract LLMToolResponse invokeWithTools(
            List<Map<String, Object>> messages,
            List<Map<String, Object>> tools,
            Object toolChoice,
            Map<String, Object> kwargs);

    /**
     * 判断是否为 thinking model。
     */
    protected boolean isThinkingModel(String modelName) {
        String lower = modelName.toLowerCase();
        return lower.contains("reasoner") || lower.contains("o1")
                || lower.contains("o3") || lower.contains("thinking");
    }
}
