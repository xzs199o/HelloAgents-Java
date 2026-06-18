package com.helloagents.core.exceptions;

/**
 * Agent 相关异常。
 */
public class AgentException extends HelloAgentsException {

    public AgentException(String message) {
        super(message);
    }

    public AgentException(String message, Throwable cause) {
        super(message, cause);
    }
}
