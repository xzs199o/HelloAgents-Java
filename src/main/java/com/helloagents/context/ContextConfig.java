package com.helloagents.context;

import lombok.Data;

/**
 * 上下文构建配置 — 封装 ContextBuilder 的所有可配置参数。
 * <p>
 * 对应 Python: {@code hello_agents/context/context_builder.py ContextConfig}
 * <p>
 * 使得系统行为可以灵活调整。特别值得注意的是 {@code reserveRatio} 参数，
 * 它确保系统指令等关键信息始终有足够的空间，不会被其他信息挤占。
 */
@Data
public class ContextConfig {

    /** 最大 token 数量 */
    private int maxTokens;

    /** 为系统指令预留的比例 (0.0-1.0) */
    private double reserveRatio;

    /** 最低相关性阈值 */
    private double minRelevance;

    /** 是否启用压缩 */
    private boolean enableCompression;

    /** 新近性权重 (0.0-1.0) */
    private double recencyWeight;

    /** 相关性权重 (0.0-1.0) */
    private double relevanceWeight;

    private ContextConfig(Builder builder) {
        this.maxTokens = builder.maxTokens;
        this.reserveRatio = builder.reserveRatio;
        this.minRelevance = builder.minRelevance;
        this.enableCompression = builder.enableCompression;
        this.recencyWeight = builder.recencyWeight;
        this.relevanceWeight = builder.relevanceWeight;
        validate();
    }

    private void validate() {
        if (reserveRatio < 0.0 || reserveRatio > 1.0) {
            throw new IllegalArgumentException("reserveRatio 必须在 [0, 1] 范围内");
        }
        if (minRelevance < 0.0 || minRelevance > 1.0) {
            throw new IllegalArgumentException("minRelevance 必须在 [0, 1] 范围内");
        }
        if (recencyWeight < 0.0 || recencyWeight > 1.0) {
            throw new IllegalArgumentException("recencyWeight 必须在 [0, 1] 范围内");
        }
        if (relevanceWeight < 0.0 || relevanceWeight > 1.0) {
            throw new IllegalArgumentException("relevanceWeight 必须在 [0, 1] 范围内");
        }
        if (Math.abs(recencyWeight + relevanceWeight - 1.0) > 1e-6) {
            throw new IllegalArgumentException("recencyWeight + relevanceWeight 必须等于 1.0");
        }
        if (maxTokens <= 0) {
            throw new IllegalArgumentException("maxTokens 必须大于 0");
        }
    }

    // ==================== 派生方法 ====================

    /**
     * 计算可用于非系统指令信息的 token 预算。
     */
    public int getAvailableTokens() {
        return (int) (maxTokens * (1.0 - reserveRatio));
    }

    /**
     * 获取保留给系统指令的 token 预算。
     */
    public int getReservedTokens() {
        return (int) (maxTokens * reserveRatio);
    }

    // ==================== Builder ====================

    public static Builder builder() {
        return new Builder();
    }

    public static ContextConfig createDefault() {
        return builder().build();
    }

    public static class Builder {
        private int maxTokens = 3000;
        private double reserveRatio = 0.2;
        private double minRelevance = 0.1;
        private boolean enableCompression = true;
        private double recencyWeight = 0.3;
        private double relevanceWeight = 0.7;

        public Builder maxTokens(int maxTokens) {
            this.maxTokens = maxTokens;
            return this;
        }

        public Builder reserveRatio(double reserveRatio) {
            this.reserveRatio = reserveRatio;
            return this;
        }

        public Builder minRelevance(double minRelevance) {
            this.minRelevance = minRelevance;
            return this;
        }

        public Builder enableCompression(boolean enableCompression) {
            this.enableCompression = enableCompression;
            return this;
        }

        public Builder recencyWeight(double recencyWeight) {
            this.recencyWeight = recencyWeight;
            return this;
        }

        public Builder relevanceWeight(double relevanceWeight) {
            this.relevanceWeight = relevanceWeight;
            return this;
        }

        public ContextConfig build() {
            return new ContextConfig(this);
        }
    }

    @Override
    public String toString() {
        return "ContextConfig{maxTokens=" + maxTokens
                + ", reserveRatio=" + reserveRatio
                + ", minRelevance=" + minRelevance
                + ", enableCompression=" + enableCompression
                + ", recencyWeight=" + recencyWeight
                + ", relevanceWeight=" + relevanceWeight
                + "}";
    }
}
