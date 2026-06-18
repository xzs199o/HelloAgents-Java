package com.helloagents.agents;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * {@link ReActAgent} 集成测试 — 真实调用 LLM。
 */
@SpringBootTest
class ReActAgentTest {

    @Autowired
    private ReActAgent reActAgent;

    @Test
    void shouldRunAndReturnResult() {
        String result = reActAgent.run("test-session", "你好，请做一个简单的自我介绍");
        assertNotNull(result);
        assertFalse(result.isBlank());
    }

    @Test
    void shouldHandleEmptyInput() {
        String result = reActAgent.run("test-session", "");
        assertNotNull(result);
    }
}
