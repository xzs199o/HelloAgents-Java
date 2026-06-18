package com.helloagents.core.exceptions;

/**
 * HelloAgents 基础异常类。
 * <p>
 * 对应 Python: {@code hello_agents/core/exceptions.py}
 */
public class HelloAgentsException extends RuntimeException {

    public HelloAgentsException(String message) {
        super(message);
    }

    public HelloAgentsException(String message, Throwable cause) {
        super(message, cause);
    }
}
