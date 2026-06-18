package com.helloagents.core.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * HelloAgents 全局配置类。
 * <p>
 * 读取 application.yml 中 {@code helloagents.*} 的所有配置项。
 * 每个嵌套静态类对应一个功能模块。
 */
@ConfigurationProperties(prefix = "helloagents")
@Data
public class HelloAgentsConfig {

    // ==================== 顶层配置字段 ====================

    /** 🔧 LLM 模型配置 — 默认模型参数（未使用 llm-providers 时的兜底） */
    private LlmConfigProperties llm = new LlmConfigProperties();

    /** 📚 上下文工程 — 历史窗口、压缩策略、工具输出截断 */
    private Context context = new Context();

    /** 📊 可观测性 — 链路追踪、日志记录 */
    private Observability observability = new Observability();

    /** 💾 会话持久化 — 历史会话的本地文件存储 */
    private Session session = new Session();

    /** 🤖 子代理机制 — 复杂任务分解为子任务 */
    private Subagent subagent = new Subagent();

    /** 🛡️ 熔断器 — LLM 调用异常保护 */
    private CircuitBreaker circuitBreaker = new CircuitBreaker();

    // ==================== 嵌套配置类 ====================

    /**
     * 📚 上下文工程配置。
     * <p>控制 Agent 的历史窗口大小、压缩策略、工具输出截断等。</p>
     */
    @Data
    public static class Context {

        /** 最大上下文窗口大小（token 数），默认 128k */
        private int contextWindow = 128000;

        /** 历史压缩触发阈值（0.0 ~ 1.0），达到该比例时触发压缩 */
        private double compressionThreshold = 0.8;

        /** 压缩时保留的最小完整对话轮次数 */
        private int minRetainRounds = 10;

        /** 工具输出最大行数，超出则截断 */
        private int toolOutputMaxLines = 2000;

        /** 工具输出最大字节数，超出则截断 */
        private int toolOutputMaxBytes = 51200;

        /** 工具输出截断方向：head（保留开头）/ tail（保留结尾） */
        private String toolOutputTruncateDirection = "head";
    }

    /**
     * 📊 可观测性配置。
     * <p>控制链路追踪日志的启用与输出目录。</p>
     */
    @Data
    public static class Observability {

        /** 是否启用链路追踪（JSONL + HTML 双格式） */
        private boolean traceEnabled = true;

        /** 追踪日志输出目录 */
        private String traceDir = "memory/traces";

        /** 是否对追踪日志中的敏感信息进行脱敏 */
        private boolean traceSanitize = true;
    }

    /**
     * 💾 会话持久化配置。
     * <p>控制历史会话的本地文件存储。</p>
     */
    @Data
    public static class Session {

        /** 是否启用会话持久化 */
        private boolean enabled = true;

        /** 会话文件存储目录 */
        private String sessionDir = "memory/sessions";
    }

    /**
     * 🤖 子代理机制配置。
     * <p>控制复杂任务分解为子任务执行的行为。</p>
     */
    @Data
    public static class Subagent {

        /** 是否启用子代理机制 */
        private boolean enabled = true;

        /** 子代理最大执行步数 */
        private int maxSteps = 15;
    }

    /**
     * 🛡️ 熔断器配置。
     * <p>保护 LLM 调用，在连续失败时暂停请求避免雪崩。</p>
     */
    @Data
    public static class CircuitBreaker {

        /** 是否启用熔断器 */
        private boolean enabled = true;

        /** 连续失败次数阈值，超过后熔断 */
        private int failureThreshold = 3;

        /** 熔断恢复时间（秒），到期后尝试恢复 */
        private int recoveryTimeout = 300;
    }
}
