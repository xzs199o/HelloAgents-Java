package com.helloagents.core.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * 多 LLM 提供商配置。
 * <p>
 * 读取 application.yml 中 helloagents.llm-providers.* 的配置。
 * <p>
 * 示例：
 * <pre>{@code
 * helloagents:
 *   llm-providers:
 *     default: deepseek
 *     configs:
 *       - name: deepseek
 *         model: deepseek-chat
 *         api-key: ${DEEPSEEK_API_KEY}
 *         base-url: https://api.deepseek.com
 *       - name: gpt4o
 *         model: gpt-4o
 *         api-key: ${OPENAI_API_KEY}
 *         base-url: https://api.openai.com/v1
 * }</pre>
 */
@ConfigurationProperties(prefix = "helloagents.llm-providers")
@Data
public class LLMProvidersProperties {

    /** 默认使用的提供商名称 */
    private String defaultProvider = "default";

    /** 所有可用的提供商配置列表 */
    private List<LLMProviderConfig> configs = new ArrayList<>();

}
