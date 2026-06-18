package com.helloagents.memory;

/**
 * 记忆类型枚举 — 模拟人类大脑的四类记忆系统。
 * <p>
 * 对应 Python: {@code hello_agents/memory/types.py MemoryType}
 */
public enum MemoryType {

    /** 工作记忆 — 临时信息，容量有限，类似 RAM */
    WORKING("working", "工作记忆"),

    /** 情景记忆 — 具体事件和经历，自传体记忆 */
    EPISODIC("episodic", "情景记忆"),

    /** 语义记忆 — 抽象知识和概念，事实性知识 */
    SEMANTIC("semantic", "语义记忆"),

    /** 感知记忆 — 多模态信息（图像、音频等） */
    PERCEPTUAL("perceptual", "感知记忆");

    private final String code;
    private final String label;

    MemoryType(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }

    /**
     * 根据 code 查找 MemoryType。
     *
     * @param code 类型代码（不区分大小写）
     * @return 对应的 MemoryType
     * @throws IllegalArgumentException 未找到匹配类型
     */
    public static MemoryType fromCode(String code) {
        for (MemoryType type : values()) {
            if (type.code.equalsIgnoreCase(code)) {
                return type;
            }
        }
        throw new IllegalArgumentException("未知的记忆类型: " + code
                + "，可选: working, episodic, semantic, perceptual");
    }
}
