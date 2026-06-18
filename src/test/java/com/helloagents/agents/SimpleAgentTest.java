package com.helloagents.agents;

import com.helloagents.core.llm.HelloAgentsLLM;
import com.helloagents.core.llm.LLMToolResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

/**
 * {@link SimpleAgent} 测试类 — 主流程测试。
 */
@SpringBootTest
class SimpleAgentTest {

    @Autowired
    private SimpleAgent simpleAgent;

    @Test
    void shouldRunAndReturnResult() {
        String result = simpleAgent.run("test-session", "你好");
        System.out.printf(result);
    }

}
