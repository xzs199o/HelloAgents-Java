package com.helloagents.core.config;

import lombok.Data;

/**
 * 单个 LLM 提供商的配置。
 * <p>
 * 对应 application.yml 中 helloagents.llm-providers.configs[] 的每一项。
 */
@Data
public class LLMProviderConfig {

    /** 唯一标识，如 "deepseek", "gpt4o", "qwen" */
    private String name;

    /** 模型名称，如 "deepseek-chat", "gpt-4o" */
    private String model;

    /** API 密钥 */
    private String apiKey;

    /** API 基础地址 */
    private String baseUrl;

    /** 请求超时（秒），默认 60 */
    private int timeout = 60;

    /** 温度参数，默认 0.7 */
    private double temperature = 0.7;

    /** 最大输出 tokens（可选） */
    private Integer maxTokens;
}
