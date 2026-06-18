package com.helloagents.memory;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 记忆项 — 增强的记忆数据模型。
 * <p>
 * 对应 Python: {@code hello_agents/memory/models.py MemoryItem}
 * <p>
 * 相比基础的 {@link Memory} 类，增加了会话 ID、时间戳结构化、
 * 标签、实体引用等丰富字段，供四种记忆类型使用。
 */
@Data
public class MemoryItem {

    private String id;
    private String content;
    private MemoryType memoryType;
    private double importance;
    private LocalDateTime timestamp;
    private String sessionId;
    private String userId;
    private Map<String, Object> metadata;

    private MemoryItem(Builder builder) {
        this.id = builder.id != null ? builder.id : UUID.randomUUID().toString();
        this.content = builder.content;
        this.memoryType = builder.memoryType;
        this.importance = builder.importance;
        this.timestamp = builder.timestamp != null ? builder.timestamp : LocalDateTime.now();
        this.sessionId = builder.sessionId;
        this.userId = builder.userId;
        this.metadata = builder.metadata != null ? new LinkedHashMap<>(builder.metadata) : new LinkedHashMap<>();
    }

    // ==================== 自定义方法 ====================

    /**
     * 返回元数据防御性拷贝，外部修改不影响内部状态。
     */
    public Map<String, Object> getMetadata() {
        return new LinkedHashMap<>(metadata);
    }

    @SuppressWarnings("unchecked")
    public <T> T getMetadataValue(String key) { return (T) metadata.get(key); }

    /**
     * 转换为基础 Memory 对象。
     */
    public Memory toMemory() {
        Map<String, Object> combinedMeta = new LinkedHashMap<>(metadata);
        combinedMeta.putIfAbsent("session_id", sessionId);
        combinedMeta.putIfAbsent("user_id", userId);
        combinedMeta.putIfAbsent("timestamp", timestamp.toString());

        return Memory.builder()
                .id(id)
                .content(content)
                .memoryType(memoryType)
                .importance(importance)
                .metadata(combinedMeta)
                .build();
    }

    public String getPreview(int maxLength) {
        if (content == null || content.length() <= maxLength) return content;
        return content.substring(0, maxLength) + "...";
    }

    @Override
    public String toString() {
        return String.format("MemoryItem{id='%s', type=%s, importance=%.2f}",
                id.substring(0, Math.min(8, id.length())), memoryType.getCode(), importance);
    }

    // ==================== Builder ====================

    public static Builder builder() { return new Builder(); }

    public static class Builder {
        private String id;
        private String content;
        private MemoryType memoryType;
        private double importance = 0.5;
        private LocalDateTime timestamp;
        private String sessionId;
        private String userId;
        private Map<String, Object> metadata;

        public Builder id(String v) { this.id = v; return this; }
        public Builder content(String v) { this.content = v; return this; }
        public Builder memoryType(MemoryType v) { this.memoryType = v; return this; }
        public Builder importance(double v) { this.importance = Math.max(0.0, Math.min(1.0, v)); return this; }
        public Builder timestamp(LocalDateTime v) { this.timestamp = v; return this; }
        public Builder sessionId(String v) { this.sessionId = v; return this; }
        public Builder userId(String v) { this.userId = v; return this; }
        public Builder metadata(Map<String, Object> v) { this.metadata = v; return this; }

        public Builder putMetadata(String key, Object value) {
            if (metadata == null) metadata = new LinkedHashMap<>();
            metadata.put(key, value);
            return this;
        }

        public MemoryItem build() {
            if (content == null || content.isBlank())
                throw new IllegalArgumentException("记忆内容不能为空");
            if (memoryType == null)
                throw new IllegalArgumentException("记忆类型不能为空");
            return new MemoryItem(this);
        }
    }
}
