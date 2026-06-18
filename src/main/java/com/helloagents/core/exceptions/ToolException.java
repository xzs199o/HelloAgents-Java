package com.helloagents.core.exceptions;

/**
 * 工具相关异常。
 */
public class ToolException extends HelloAgentsException {

    public ToolException(String message) {
        super(message);
    }

    public ToolException(String message, Throwable cause) {
        super(message, cause);
    }
}
