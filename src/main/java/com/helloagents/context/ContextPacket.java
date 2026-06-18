package com.helloagents.context;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 候选信息包 — ContextBuilder 的基本信息单元。
 * <p>
 * 对应 Python: {@code hello_agents/context/context_builder.py ContextPacket}
 * <p>
 * 每个候选信息都会被封装为一个 ContextPacket，包含内容、时间戳、token 数量和相关性分数等核心属性。
 * 这种统一的数据结构简化了后续的选择和排序逻辑。
 */
@Data
public class ContextPacket {

    /** 信息内容 */
    private String content;

    /** 时间戳 */
    private LocalDateTime timestamp;

    /** Token 数量 */
    private int tokenCount;

    /** 相关性分数 (0.0-1.0) */
    private double relevanceScore;

    /** 可选的元数据 */
    private Map<String, Object> metadata;

    private ContextPacket(Builder builder) {
        this.content = builder.content;
        this.timestamp = builder.timestamp != null ? builder.timestamp : LocalDateTime.now();
        this.tokenCount = builder.tokenCount;
        this.relevanceScore = Math.max(0.0, Math.min(1.0, builder.relevanceScore));
        this.metadata = builder.metadata != null ? builder.metadata : new LinkedHashMap<>();
    }

    // ==================== 自定义 Setter ====================

    public void setRelevanceScore(double relevanceScore) {
        this.relevanceScore = Math.max(0.0, Math.min(1.0, relevanceScore));
    }

    /**
     * 获取元数据中的类型标识。
     */
    public String getType() {
        Object type = metadata.get("type");
        return type != null ? String.valueOf(type) : "general";
    }

    /**
     * 获取元数据中的优先级。
     */
    public String getPriority() {
        Object priority = metadata.get("priority");
        return priority != null ? String.valueOf(priority) : "normal";
    }

    /**
     * 是否为高优先级包（系统指令等）。
     */
    public boolean isHighPriority() {
        return "high".equals(getPriority());
    }

    // ==================== Builder ====================

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private String content;
        private LocalDateTime timestamp;
        private int tokenCount;
        private double relevanceScore = 0.5;
        private Map<String, Object> metadata;

        public Builder content(String content) {
            this.content = content;
            return this;
        }

        public Builder timestamp(LocalDateTime timestamp) {
            this.timestamp = timestamp;
            return this;
        }

        public Builder tokenCount(int tokenCount) {
            this.tokenCount = tokenCount;
            return this;
        }

        public Builder relevanceScore(double relevanceScore) {
            this.relevanceScore = relevanceScore;
            return this;
        }

        public Builder metadata(Map<String, Object> metadata) {
            this.metadata = metadata;
            return this;
        }

        public Builder putMetadata(String key, Object value) {
            if (this.metadata == null) {
                this.metadata = new LinkedHashMap<>();
            }
            this.metadata.put(key, value);
            return this;
        }

        public ContextPacket build() {
            if (content == null || content.isBlank()) {
                throw new IllegalArgumentException("ContextPacket content must not be empty");
            }
            if (tokenCount < 0) {
                throw new IllegalArgumentException("ContextPacket tokenCount must be >= 0");
            }
            return new ContextPacket(this);
        }
    }

    @Override
    public String toString() {
        return "ContextPacket{type=" + getType()
                + ", tokenCount=" + tokenCount
                + ", relevanceScore=" + String.format("%.2f", relevanceScore)
                + ", content=" + (content.length() > 50 ? content.substring(0, 50) + "..." : content)
                + "}";
    }
}
