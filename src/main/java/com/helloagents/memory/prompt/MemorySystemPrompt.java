package com.helloagents.memory.prompt;

/**
 * 记忆系统提示词 — 为 Agent 提供记忆能力的使用说明。
 * <p>
 * 当注入到 Agent 的 system prompt 中时，LLM 会知晓如何利用
 * {@code memory} 工具进行自主记忆管理 — 何时保存、何时检索。
 * <p>
 * 使用方式：将 {@link #getMemoryPrompt()} 的返回值拼接到 Agent 的 system prompt 末尾。
 */
public final class MemorySystemPrompt {

    private MemorySystemPrompt() {}

    /** 是否启用记忆指示词 */
    private static boolean enabled = true;

    /** 默认的 memory_type 参数值 */
    private static String defaultMemoryType = "episodic";

    /** 完整版提示词模板 — 使用 %s 占位符注入默认记忆类型 */
    private static final String FULL_PROMPT_TEMPLATE = """

            ## 记忆能力
            你拥有一个完整的记忆系统，可以通过 `memory` 工具进行自主记忆管理。

            ### 可用操作
            - **添加记忆**：调用 `memory` 工具，参数 `action=add`
              - `content` — 要记住的内容（必填）
              - `memory_type` — 记忆类型：working（临时）/ episodic（情景）/ semantic（语义）
              - `importance` — 重要性 0.0\uff5e1.0（越高越重要）

            - **检索记忆**：调用 `memory` 工具，参数 `action=search`
              - `query` — 搜索关键词（必填）
              - `limit` — 返回条数上限

            - **遗忘记忆**：调用 `memory` 工具，参数 `action=forget`
              - `strategy` — 策略：importance_based / time_based / capacity_based

            - **整合记忆**：调用 `memory` 工具，参数 `action=consolidate`

            ### 何时应该保存记忆
            - 用户明确说"记住"时
            - 用户告知了重要的个人信息（姓名、偏好、习惯、配置等）
            - 对话中出现了值得长期保留的关键信息
            - 任务执行过程中产生了重要的中间成果

            ### 何时应该检索记忆
            - 用户询问"我之前说过"、"还记得吗"等
            - 当前问题可能需要历史上下文
            - 需要回忆用户偏好或过去决策

            ### 记忆类型选择建议
            - `working` — 短期、当前任务相关的临时记忆
            - `episodic` — 值得长期保留的事件和经验（默认）
            - `semantic` — 知识点、概念、实体关系等结构化知识

            优先使用 `%s` 类型保存一般性记忆。
            """;

    /** 简短版提示词模板 */
    private static final String SHORT_PROMPT_TEMPLATE = """

            ## 记忆能力
            你拥有 `memory` 工具（action: add/search/forget/consolidate）。
            - 遇到重要信息时用 `action=add` 保存
            - 需要回忆时用 `action=search` 检索
            - 重要个人信息自动保存到 %s 类型
            """;

    /**
     * 获取记忆系统提示词片段。
     * <p>
     * 推荐追加到 Agent system prompt 的末尾。
     */
    public static String getMemoryPrompt() {
        if (!enabled) return "";
        return String.format(FULL_PROMPT_TEMPLATE, defaultMemoryType);
    }

    /**
     * 获取简短的记忆提示词（适用于 ReAct 等空间有限的场景）。
     */
    public static String getShortMemoryPrompt() {
        if (!enabled) return "";
        return String.format(SHORT_PROMPT_TEMPLATE, defaultMemoryType);
    }

    /**
     * 启用/禁用记忆提示词。
     */
    public static void setEnabled(boolean enabled) {
        MemorySystemPrompt.enabled = enabled;
    }

    /**
     * 设置默认记忆类型。
     */
    public static void setDefaultMemoryType(String memoryType) {
        MemorySystemPrompt.defaultMemoryType = memoryType;
    }
}
