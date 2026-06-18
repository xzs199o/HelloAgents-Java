package com.helloagents.core.llm;

import com.helloagents.core.config.LLMProviderConfig;
import com.helloagents.core.config.LLMProvidersProperties;
import lombok.Getter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * LLM 注册表 — 管理多个 LLM 提供商实例。
 */
@Getter
public class LLMRegistry {

    private static final Logger log = LoggerFactory.getLogger(LLMRegistry.class);

    private final Map<String, HelloAgentsLLM> providers = new LinkedHashMap<>();
    private final String defaultProviderName;

    /**
     * @param properties 多 LLM 提供商配置
     */
    public LLMRegistry(LLMProvidersProperties properties) {
        this.defaultProviderName = properties.getDefaultProvider();

        for (LLMProviderConfig cfg : properties.getConfigs()) {
            HelloAgentsLLM llm = createLLM(cfg);
            providers.put(cfg.getName(), llm);
            log.info("📡 已注册 LLM 提供商: name={}, model={}, baseUrl={}",
                    cfg.getName(), cfg.getModel(), cfg.getBaseUrl());
        }

        log.info("📡 LLMRegistry 初始化完成，共 {} 个提供商，默认: {}",
                providers.size(), defaultProviderName);
    }

    /**
     * 获取默认 LLM 提供商。
     */
    public HelloAgentsLLM getDefault() {
        HelloAgentsLLM llm = providers.get(defaultProviderName);
        if (llm == null) {
            // 如果没有配置多提供商，回退到第一个
            llm = providers.values().stream().findFirst().orElse(null);
        }
        if (llm == null) {
            throw new IllegalStateException("没有可用的 LLM 提供商，请检查 helloagents.llm-providers 配置");
        }
        return llm;
    }

    /**
     * 按名称获取指定 LLM 提供商。
     *
     * @param name 提供商名称，如 "deepseek", "gpt4o"
     * @return LLM 实例
     * @throws IllegalArgumentException 未找到指定名称的提供商
     */
    public HelloAgentsLLM get(String name) {
        HelloAgentsLLM llm = providers.get(name);
        if (llm == null) {
            throw new IllegalArgumentException("未找到 LLM 提供商: " + name
                    + "，可用: " + providers.keySet());
        }
        return llm;
    }

    /**
     * 获取所有可用提供商名称。
     */
    public Map<String, HelloAgentsLLM> getAll() {
        return Map.copyOf(providers);
    }

    /**
     * 从配置创建 LLM 实例。
     */
    private HelloAgentsLLM createLLM(LLMProviderConfig cfg) {
        return new HelloAgentsLLM(
                cfg.getModel(),
                cfg.getApiKey(),
                cfg.getBaseUrl(),
                cfg.getTemperature(),
                cfg.getMaxTokens(),
                cfg.getTimeout()
        );
    }
}
