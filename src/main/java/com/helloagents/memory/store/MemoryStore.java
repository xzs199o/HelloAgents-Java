package com.helloagents.memory.store;

import com.helloagents.memory.MemoryItem;
import com.helloagents.memory.MemoryType;
import com.helloagents.memory.config.MemoryConfig;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

/**
 * 记忆存储层 — 纯内存存储，支持 TTL 过期和类型分区。
 * <p>
 * 对应 Python: {@code hello_agents/memory/store.py MemoryStore}
 * <p>
 * 作为本地缓冲层，后续可对接 Qdrant / Neo4j 实现持久化。
 */
public class MemoryStore {

    private final MemoryConfig config;
    private final Map<MemoryType, List<MemoryItem>> storeByType;
    private final Map<String, MemoryItem> indexById;

    public MemoryStore(MemoryConfig config) {
        this.config = config;
        this.storeByType = new ConcurrentHashMap<>();
        this.indexById = new ConcurrentHashMap<>();
        for (MemoryType type : MemoryType.values()) {
            storeByType.put(type, new CopyOnWriteArrayList<>());
        }
    }

    // ==================== 写操作 ====================

    /**
     * 添加一条记忆。
     */
    public String add(MemoryItem item) {
        storeByType.get(item.getMemoryType()).add(item);
        indexById.put(item.getId(), item);
        return item.getId();
    }

    /**
     * 根据 ID 删除。
     */
    public boolean remove(String id) {
        MemoryItem item = indexById.remove(id);
        if (item != null) {
            storeByType.get(item.getMemoryType()).remove(item);
            return true;
        }
        return false;
    }

    /**
     * 更新内容（保持其他字段不变）。
     */
    public boolean update(String id, String newContent) {
        MemoryItem old = indexById.get(id);
        if (old == null) return false;

        MemoryItem updated = MemoryItem.builder()
                .id(old.getId())
                .content(newContent)
                .memoryType(old.getMemoryType())
                .importance(old.getImportance())
                .timestamp(old.getTimestamp())
                .sessionId(old.getSessionId())
                .userId(old.getUserId())
                .metadata(old.getMetadata())
                .build();

        // 替换
        indexById.put(id, updated);
        List<MemoryItem> list = storeByType.get(old.getMemoryType());
        int idx = list.indexOf(old);
        if (idx >= 0) list.set(idx, updated);
        return true;
    }

    /**
     * 清空所有记忆。
     */
    public int clearAll() {
        int count = indexById.size();
        for (List<MemoryItem> list : storeByType.values()) list.clear();
        indexById.clear();
        return count;
    }

    // ==================== 读操作 ====================

    /**
     * 按 ID 获取。
     */
    public Optional<MemoryItem> getById(String id) {
        return Optional.ofNullable(indexById.get(id));
    }

    /**
     * 按 userId 和 sessionId 获取记忆。
     */
    public List<MemoryItem> getByUserAndSession(String userId, String sessionId) {
        return indexById.values().stream()
                .filter(item -> userId.equals(item.getUserId()))
                .filter(item -> sessionId == null || sessionId.equals(item.getSessionId()))
                .collect(Collectors.toList());
    }

    /**
     * 获取指定类型的所有记忆（副本）。
     */
    public List<MemoryItem> getByType(MemoryType type) {
        return new ArrayList<>(storeByType.get(type));
    }

    /**
     * 获取跨类型的全部记忆（未过期）。
     */
    public List<MemoryItem> getAll(Collection<MemoryType> types, int ttlMinutes) {
        List<MemoryItem> all = new ArrayList<>();
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(ttlMinutes);
        for (MemoryType type : types) {
            for (MemoryItem item : storeByType.get(type)) {
                if (item.getTimestamp().isAfter(cutoff)) {
                    all.add(item);
                }
            }
        }
        return all;
    }

    /**
     * 移除过期的记忆（按 TTL）。
     */
    public int expireByTtl(int ttlMinutes) {
        int count = 0;
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(ttlMinutes);
        for (MemoryType type : MemoryType.values()) {
            List<MemoryItem> list = storeByType.get(type);
            List<MemoryItem> expired = list.stream()
                    .filter(item -> item.getTimestamp().isBefore(cutoff))
                    .toList();
            for (MemoryItem item : expired) {
                list.remove(item);
                indexById.remove(item.getId());
                count++;
            }
        }
        return count;
    }

    /**
     * 移除指定类型中最低优先级的记忆，直到低于容量上限。
     *
     * @return 移除的数量
     */
    public int enforceCapacity(MemoryType type, int maxCapacity) {
        List<MemoryItem> list = storeByType.get(type);
        if (list.size() <= maxCapacity) return 0;

        int excess = list.size() - maxCapacity;
        List<MemoryItem> sorted = list.stream()
                .sorted(Comparator.comparingDouble(MemoryItem::getImportance))
                .toList();

        int removed = 0;
        for (MemoryItem item : sorted) {
            if (removed >= excess) break;
            if (list.remove(item)) {
                indexById.remove(item.getId());
                removed++;
            }
        }
        return removed;
    }

    /**
     * 获取统计信息。
     */
    public Map<String, Integer> getTypeCounts() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (MemoryType type : MemoryType.values()) {
            counts.put(type.getCode() + "_count", storeByType.get(type).size());
        }
        return counts;
    }

    public int totalCount() { return indexById.size(); }
}
