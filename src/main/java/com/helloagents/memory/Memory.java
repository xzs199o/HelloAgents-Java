package com.helloagents.memory;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 记忆实体 — 表示一条记忆记录。
 * <p>
 * 对应 Python: {@code hello_agents/memory/models.py Memory}
 * <p>
 * 每条记忆包含内容、类型、重要性、时间戳等元数据，
 * 支持丰富的上下文信息附加。
 */
@Data
public class Memory {

    /** 唯一标识 */
    private String id;

    /** 记忆内容 */
    private String content;

    /** 记忆类型 */
    private MemoryType memoryType;

    /** 重要性 (0.0 ~ 1.0) */
    private double importance;

    /** 创建时间 */
    private LocalDateTime createdAt;

    /** 最后访问时间 */
    private LocalDateTime lastAccessedAt;

    /** 访问次数 */
    private int accessCount;

    /** 扩展元数据 */
    private Map<String, Object> metadata;

    private Memory(Builder builder) {
        this.id = builder.id != null ? builder.id : UUID.randomUUID().toString();
        this.content = builder.content;
        this.memoryType = builder.memoryType;
        this.importance = builder.importance;
        this.createdAt = builder.createdAt != null ? builder.createdAt : LocalDateTime.now();
        this.lastAccessedAt = this.createdAt;
        this.accessCount = 0;
        this.metadata = builder.metadata != null ? new LinkedHashMap<>(builder.metadata) : new LinkedHashMap<>();
    }

    // ==================== 自定义方法 ====================

    /**
     * 返回元数据防御性拷贝，外部修改不影响内部状态。
     */
    public Map<String, Object> getMetadata() {
        return new LinkedHashMap<>(metadata);
    }

    /**
     * 获取元数据中的指定字段。
     *
     * @param key 字段名
     * @return 字段值，不存在返回 null
     */
    @SuppressWarnings("unchecked")
    public <T> T getMetadataValue(String key) {
        return (T) metadata.get(key);
    }

    /**
     * 标记记忆被访问（更新访问时间和计数）。
     */
    public void markAccessed() {
        this.lastAccessedAt = LocalDateTime.now();
        this.accessCount++;
    }

    /**
     * 获取记忆的简短摘要。
     *
     * @param maxLength 摘要最大长度
     * @return 截断后的内容摘要
     */
    public String getPreview(int maxLength) {
        if (content == null || content.length() <= maxLength) {
            return content;
        }
        return content.substring(0, maxLength) + "...";
    }

    @Override
    public String toString() {
        return String.format("Memory{id='%s', type=%s, importance=%.2f, content='%s'}",
                id.substring(0, Math.min(8, id.length())), memoryType.getCode(), importance, getPreview(50));
    }

    // ==================== Builder ====================

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private String id;
        private String content;
        private MemoryType memoryType;
        private double importance = 0.5;
        private LocalDateTime createdAt;
        private Map<String, Object> metadata;

        public Builder id(String id) {
            this.id = id;
            return this;
        }

        public Builder content(String content) {
            this.content = content;
            return this;
        }

        public Builder memoryType(MemoryType memoryType) {
            this.memoryType = memoryType;
            return this;
        }

        public Builder importance(double importance) {
            this.importance = Math.max(0.0, Math.min(1.0, importance));
            return this;
        }

        public Builder createdAt(LocalDateTime createdAt) {
            this.createdAt = createdAt;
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

        public Memory build() {
            if (content == null || content.isBlank()) {
                throw new IllegalArgumentException("记忆内容不能为空");
            }
            if (memoryType == null) {
                throw new IllegalArgumentException("记忆类型不能为空");
            }
            return new Memory(this);
        }
    }
}
