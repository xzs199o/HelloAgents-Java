package com.helloagents.core.llm;

import com.helloagents.core.exceptions.LLMException;
import com.helloagents.core.llm.adapter.BaseLLMAdapter;
import com.helloagents.core.llm.adapter.OpenAIAdapter;
import lombok.Data;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * HelloAgents 统一 LLM 客户端。
 * <p>
 * 对应 Python: {@code hello_agents/core/llm.py HelloAgentsLLM}
 * <p>
 * 设计理念：
 * <ul>
 *   <li>统一配置：只需 model、apiKey、baseUrl、timeout</li>
 *   <li>自动适配：根据 baseUrl 自动选择适配器（目前默认 OpenAI 兼容）</li>
 *   <li>统计信息：返回 token 使用量、耗时等信息</li>
 *   <li>Thinking Model：自动识别并处理推理过程（o1、deepseek-reasoner 等）</li>
 * </ul>
 * <p>
 * 支持的接口：
 * <ul>
 *   <li>OpenAI 及所有兼容接口（DeepSeek、Qwen、Kimi、智谱、Ollama 等）</li>
 * </ul>
 */
@Data
public class HelloAgentsLLM {

    private static final Logger log = LoggerFactory.getLogger(HelloAgentsLLM.class);

    private String model;
    private String apiKey;
    private String baseUrl;
    private int timeout;
    private double temperature;
    private Integer maxTokens;

    private final BaseLLMAdapter adapter;

    /** 最后一次调用的统计信息（用于流式调用） */
    private StreamStats lastCallStats;

    /**
     * 创建 LLM 客户端。
     *
     * @param model       模型名称
     * @param apiKey      API 密钥
     * @param baseUrl     服务地址
     * @param temperature 温度参数（默认 0.7）
     * @param maxTokens   最大输出 tokens（可选）
     * @param timeout     超时秒数（默认 60）
     */
    public HelloAgentsLLM(String model, String apiKey, String baseUrl,
                          double temperature, Integer maxTokens, int timeout) {
        this.model = model;
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
        this.temperature = temperature;
        this.maxTokens = maxTokens;
        this.timeout = timeout;

        // 创建适配器（目前仅 OpenAI 兼容，后续可扩展）
        this.adapter = createAdapter();

        log.info("🤖 HelloAgentsLLM 初始化完成: model={}, baseUrl={}", model, baseUrl);
    }

    /**
     * 工厂方法：从环境变量创建 LLM 客户端。
     * <p>
     * 读取环境变量：
     * <ul>
     *   <li>HELLOAGENTS_LLM_MODEL — 模型名称</li>
     *   <li>HELLOAGENTS_LLM_API_KEY — API 密钥</li>
     *   <li>HELLOAGENTS_LLM_BASE_URL — 服务地址</li>
     *   <li>HELLOAGENTS_LLM_TIMEOUT — 超时（默认 60）</li>
     *   <li>HELLOAGENTS_LLM_TEMPERATURE — 温度（默认 0.7）</li>
     *   <li>HELLOAGENTS_LLM_MAX_TOKENS — 最大输出 tokens</li>
     * </ul>
     */
    public static HelloAgentsLLM fromEnv() {
        String model = System.getenv("HELLOAGENTS_LLM_MODEL");
        String apiKey = System.getenv("HELLOAGENTS_LLM_API_KEY");
        String baseUrl = System.getenv("HELLOAGENTS_LLM_BASE_URL");
        int timeout = parseIntEnv("HELLOAGENTS_LLM_TIMEOUT", 60);
        double temperature = parseDoubleEnv("HELLOAGENTS_LLM_TEMPERATURE", 0.7);
        Integer maxTokens = null;
        String maxTokensStr = System.getenv("HELLOAGENTS_LLM_MAX_TOKENS");
        if (maxTokensStr != null && !maxTokensStr.isBlank()) {
            maxTokens = Integer.parseInt(maxTokensStr);
        }

        if (model == null || apiKey == null || baseUrl == null) {
            throw new LLMException("必须提供 HELLOAGENTS_LLM_MODEL, HELLOAGENTS_LLM_API_KEY, HELLOAGENTS_LLM_BASE_URL 环境变量");
        }

        return new HelloAgentsLLM(model, apiKey, baseUrl, temperature, maxTokens, timeout);
    }

    // ==================== 核心方法 ====================

    /**
     * 非流式调用 LLM。
     * <p>
     * 对应 Python: {@code invoke(messages)}
     *
     * @param messages 消息列表，格式为 [{"role": "user", "content": "..."}]
     * @return LLM 响应对象
     */
    public LLMResponse invoke(List<Map<String, Object>> messages) {
        return invoke(messages, Map.of());
    }

    /**
     * 非流式调用 LLM（带额外参数）。
     *
     * @param messages 消息列表
     * @param kwargs   额外参数（temperature, max_tokens 等）
     * @return LLM 响应对象
     */
    public LLMResponse invoke(List<Map<String, Object>> messages, Map<String, Object> kwargs) {
        log.info("🧠 正在调用 {} 模型（非流式）...", model);

        Map<String, Object> mergedKwargs = new LinkedHashMap<>(kwargs);
        if (!kwargs.containsKey("temperature")) {
            mergedKwargs.put("temperature", temperature);
        }
        if (maxTokens != null && !kwargs.containsKey("max_tokens")) {
            mergedKwargs.put("max_tokens", maxTokens);
        }

        try {
            LLMResponse response = adapter.invoke(messages, mergedKwargs);
            log.info("✅ LLM 响应成功: tokens={}, latency={}ms",
                    response.getTotalTokens(), response.getLatencyMs());
            return response;
        } catch (Exception e) {
            log.error("❌ LLM 调用失败: {}", e.getMessage());
            throw new LLMException("LLM 调用失败: " + e.getMessage(), e);
        }
    }

    /**
     * 流式调用 LLM。
     * <p>
     * 对应 Python: {@code stream_invoke(messages)} / {@code think(messages)}
     *
     * @param messages 消息列表
     * @return 流式响应文本片段迭代器
     */
    public Iterator<String> streamInvoke(List<Map<String, Object>> messages) {
        return streamInvoke(messages, Map.of());
    }

    /**
     * 流式调用 LLM（带额外参数）。
     *
     * @param messages 消息列表
     * @param kwargs   额外参数
     * @return 流式响应文本片段迭代器
     */
    public Iterator<String> streamInvoke(List<Map<String, Object>> messages, Map<String, Object> kwargs) {
        log.info("🧠 正在调用 {} 模型（流式）...", model);

        Map<String, Object> mergedKwargs = new LinkedHashMap<>(kwargs);
        if (!kwargs.containsKey("temperature")) {
            mergedKwargs.put("temperature", temperature);
        }
        if (maxTokens != null && !kwargs.containsKey("max_tokens")) {
            mergedKwargs.put("max_tokens", maxTokens);
        }

        return adapter.streamInvoke(messages, mergedKwargs);
    }

    /**
     * 流式调用并打印输出（类似 Python 的 think 方法）。
     *
     * @param messages 消息列表
     * @return 完整响应文本
     */
    public String think(List<Map<String, Object>> messages) {
        return think(messages, Map.of());
    }

    /**
     * 流式调用并打印输出（带额外参数）。
     *
     * @param messages 消息列表
     * @param kwargs   额外参数
     * @return 完整响应文本
     */
    public String think(List<Map<String, Object>> messages, Map<String, Object> kwargs) {
        System.out.println("🧠 正在调用 " + model + " 模型...");
        StringBuilder collected = new StringBuilder();

        try {
            Iterator<String> iterator = streamInvoke(messages, kwargs);
            while (iterator.hasNext()) {
                String chunk = iterator.next();
                System.out.print(chunk);
                System.out.flush();
                collected.append(chunk);
            }
            System.out.println();
            System.out.println("✅ 大语言模型响应成功");
        } catch (Exception e) {
            System.out.println("❌ 调用LLM API时发生错误: " + e.getMessage());
            throw new LLMException("LLM 流式调用失败", e);
        }

        return collected.toString();
    }

    /**
     * 工具调用（Function Calling）。
     * <p>
     * 对应 Python: {@code invoke_with_tools(messages, tools, tool_choice)}
     *
     * @param messages   消息列表
     * @param tools      工具 schema 列表
     * @param toolChoice 工具选择策略
     * @return 工具调用响应
     */
    public LLMToolResponse invokeWithTools(
            List<Map<String, Object>> messages,
            List<Map<String, Object>> tools,
            Object toolChoice) {
        Map<String, Object> kwargs = Map.of("temperature", temperature);
        return invokeWithTools(messages, tools, toolChoice, kwargs);
    }

    /**
     * 工具调用（带额外参数）。
     *
     * @param messages   消息列表
     * @param tools      工具 schema 列表
     * @param toolChoice 工具选择策略
     * @param kwargs     额外参数
     * @return 工具调用响应
     */
    public LLMToolResponse invokeWithTools(
            List<Map<String, Object>> messages,
            List<Map<String, Object>> tools,
            Object toolChoice,
            Map<String, Object> kwargs) {

        log.info("🧠 正在调用 {} 模型（Function Calling）...", model);

        Map<String, Object> mergedKwargs = new LinkedHashMap<>(kwargs);
        if (!kwargs.containsKey("temperature")) {
            mergedKwargs.put("temperature", temperature);
        }
        if (maxTokens != null && !kwargs.containsKey("max_tokens")) {
            mergedKwargs.put("max_tokens", maxTokens);
        }

        try {
            LLMToolResponse response = adapter.invokeWithTools(messages, tools, toolChoice, mergedKwargs);
            log.info("✅ Function Calling 响应成功: toolCalls={}, latency={}ms",
                    response.hasToolCalls() ? response.getToolCalls().size() : 0,
                    response.getLatencyMs());
            return response;
        } catch (Exception e) {
            log.error("❌ Function Calling 调用失败: {}", e.getMessage());
            throw new LLMException("Function Calling 调用失败: " + e.getMessage(), e);
        }
    }

    // ==================== 适配器创建 ====================

    /**
     * 创建适配器。
     * 目前仅实现 OpenAI 兼容适配器，后续可根据 baseUrl 自动选择。
     */
    private BaseLLMAdapter createAdapter() {
        // TODO: 根据 baseUrl 自动选择适配器（Anthropic、Gemini 等）
        return new OpenAIAdapter(apiKey, baseUrl, timeout, model);
    }

    // ==================== 工具方法 ====================

    private static int parseIntEnv(String key, int defaultValue) {
        String val = System.getenv(key);
        if (val == null || val.isBlank()) return defaultValue;
        try {
            return Integer.parseInt(val);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private static double parseDoubleEnv(String key, double defaultValue) {
        String val = System.getenv(key);
        if (val == null || val.isBlank()) return defaultValue;
        try {
            return Double.parseDouble(val);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
}
