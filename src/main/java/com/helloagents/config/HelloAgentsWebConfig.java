package com.helloagents.config;

import com.helloagents.agents.Agent;
import com.helloagents.agents.ReActAgent;
import com.helloagents.core.config.HelloAgentsConfig;
import com.helloagents.core.llm.LLMRegistry;
import com.helloagents.tools.ToolRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * HelloAgents Web 配置 — 提供 REST API 相关的 Bean。
 */
@Configuration
public class HelloAgentsWebConfig {

    private final LLMRegistry llmRegistry;
    private final ToolRegistry toolRegistry;
    private final HelloAgentsConfig config;

    public HelloAgentsWebConfig(LLMRegistry llmRegistry, ToolRegistry toolRegistry, HelloAgentsConfig config) {
        this.llmRegistry = llmRegistry;
        this.toolRegistry = toolRegistry;
        this.config = config;
    }

    /**
     * 创建一个默认的 ReAct Agent。
     */
    @Bean
    public Agent defaultAgent() {
        return new ReActAgent("assistant", llmRegistry.getDefault(), null, config, toolRegistry, 5);
    }
}
