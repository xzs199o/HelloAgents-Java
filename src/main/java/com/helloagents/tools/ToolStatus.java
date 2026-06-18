package com.helloagents.tools;

/**
 * 工具执行状态枚举。
 * <p>
 * 对应 Python: {@code hello_agents/tools/response.py ToolStatus}
 */
public enum ToolStatus {
    /** 任务完全按预期执行 */
    SUCCESS("success"),
    /** 结果可用但存在折扣（截断、回退、部分失败） */
    PARTIAL("partial"),
    /** 无有效结果（致命错误） */
    ERROR("error");

    private final String value;

    ToolStatus(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    public static ToolStatus fromValue(String value) {
        for (ToolStatus status : values()) {
            if (status.value.equals(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("Unknown ToolStatus: " + value);
    }
}
