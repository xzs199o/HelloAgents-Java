package com.helloagents.core.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * LLM 模型配置 — 专门管理与大语言模型连接相关的配置项。
 * <p>
 * 读取 application.yml 中 helloagents.llm.* 的配置。
 * <p>
 * 从 {@link HelloAgentsConfig} 中独立出来的模型信息专用类。
 */
@Data
@ConfigurationProperties(prefix = "helloagents.llm")
public class LlmConfigProperties {

    /** 模型名称 */
    public String model;

    /** API 密钥 */
    public String apiKey;

    /** API 基础地址 */
    public String baseUrl;

    /** 请求超时秒数 */
    public int timeout;

    /** 温度参数 */
    public double temperature;

    /** 最大输出 tokens（可选） */
    public Integer maxTokens;
}
