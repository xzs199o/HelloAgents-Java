package com.helloagents;

import com.helloagents.core.config.HelloAgentsConfig;
import com.helloagents.core.llm.HelloAgentsLLM;
import com.helloagents.tools.ToolRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.*;

/**
 * HelloAgents-Java 应用测试。
 */
@SpringBootTest
class HelloAgentsApplicationTests {

    @Autowired(required = false)
    private HelloAgentsConfig config;

    @Autowired(required = false)
    private HelloAgentsLLM llm;

    @Autowired(required = false)
    private ToolRegistry toolRegistry;

    @Test
    void contextLoads() {
        assertNotNull(config, "配置加载失败");
    }

    @Test
    void llmConfigShouldBeLoaded() {
        assertNotNull(config);
        assertNotNull(config.getLlm());
        assertNotNull(config.getLlm().getModel());
    }

    @Test
    void toolRegistryShouldHaveBuiltinTools() {
        assertNotNull(toolRegistry);
        assertFalse(toolRegistry.listTools().isEmpty(),
                "工具注册表应包含内置工具");
    }
}
