package com.helloagents.core.exceptions;

/**
 * LLM 相关异常。
 * <p>
 * 对应 Python: {@code LLMException}
 */
public class LLMException extends HelloAgentsException {

    public LLMException(String message) {
        super(message);
    }

    public LLMException(String message, Throwable cause) {
        super(message, cause);
    }
}
