package com.helloagents.tools;

/**
 * 工具错误码定义。
 * <p>
 * 对应 Python: {@code hello_agents/tools/errors.py ToolErrorCode}
 */
public final class ToolErrorCode {

    private ToolErrorCode() {}

    // 资源相关错误
    public static final String NOT_FOUND = "NOT_FOUND";
    public static final String ACCESS_DENIED = "ACCESS_DENIED";
    public static final String PERMISSION_DENIED = "PERMISSION_DENIED";
    public static final String IS_DIRECTORY = "IS_DIRECTORY";
    public static final String BINARY_FILE = "BINARY_FILE";

    // 参数相关错误
    public static final String INVALID_PARAM = "INVALID_PARAM";
    public static final String INVALID_FORMAT = "INVALID_FORMAT";

    // 执行相关错误
    public static final String EXECUTION_ERROR = "EXECUTION_ERROR";
    public static final String TIMEOUT = "TIMEOUT";
    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";

    // 状态相关错误
    public static final String CONFLICT = "CONFLICT";
    public static final String CIRCUIT_OPEN = "CIRCUIT_OPEN";

    // 网络相关错误
    public static final String NETWORK_ERROR = "NETWORK_ERROR";
    public static final String API_ERROR = "API_ERROR";
    public static final String RATE_LIMIT = "RATE_LIMIT";
}
