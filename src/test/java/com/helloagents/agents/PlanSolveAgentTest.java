package com.helloagents.agents;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * {@link PlanSolveAgent} 集成测试 — 真实调用 LLM。
 */
@SpringBootTest
class PlanSolveAgentTest {

    @Autowired
    private PlanSolveAgent planSolveAgent;

    @Test
    void shouldRunAndReturnResult() {
        String result = planSolveAgent.run("test-session", "分析项目结构");
        assertNotNull(result);
        assertFalse(result.isBlank());
    }

    @Test
    void shouldHandleEmptyInput() {
        String result = planSolveAgent.run("test-session", "");
        assertNotNull(result);
    }
}
