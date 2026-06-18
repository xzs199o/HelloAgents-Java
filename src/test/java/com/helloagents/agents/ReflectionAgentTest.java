package com.helloagents.agents;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * {@link ReflectionAgent} 集成测试 — 真实调用 LLM。
 */
@SpringBootTest
class ReflectionAgentTest {

    @Autowired
    private ReflectionAgent reflectionAgent;

    @Test
    void shouldRunAndReturnResult() {
        String result = reflectionAgent.run("test-session", "写一首诗");
        assertNotNull(result);
        assertFalse(result.isBlank());
    }

    @Test
    void shouldHandleEmptyInput() {
        String result = reflectionAgent.run("test-session", "");
        assertNotNull(result);
    }
}
