package com.helloagents.memory.type;

import com.helloagents.memory.MemoryItem;
import com.helloagents.memory.MemoryType;
import com.helloagents.memory.config.MemoryConfig;
import com.helloagents.memory.store.MemoryStore;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 工作记忆实现 — 容量有限 + TTL 自动清理，纯内存存储。
 * <p>
 * 对应 Python: {@code hello_agents/memory/types/working.py WorkingMemory}
 * <p>
 * 特点：
 * <ul>
 *   <li>容量有限（默认 50 条）+ TTL 自动清理</li>
 *   <li>纯内存存储，访问速度极快</li>
 *   <li>混合检索：TF-IDF 向量化 + 关键词匹配</li>
 * </ul>
 */
public class WorkingMemory extends BaseMemory {

    public WorkingMemory(MemoryConfig config, MemoryStore store) {
        super(config, store);
    }

    @Override
    public String getTypeName() { return "working"; }

    @Override
    public String add(MemoryItem item) {
        // 过期清理
        int expired = store.expireByTtl(config.getWorkingMemoryTtlMinutes());
        if (expired > 0) {
            // logger would be nice here
        }

        // 容量管理 — 超出时移除最不重要的
        store.enforceCapacity(MemoryType.WORKING, config.getWorkingMemoryCapacity());

        return store.add(item);
    }

    @Override
    public List<MemoryItem> retrieve(String query, int limit, Map<String, Object> kwargs) {
        // 先清理过期
        store.expireByTtl(config.getWorkingMemoryTtlMinutes());

        // 提取过滤参数
        double minImportance = kwargs != null && kwargs.containsKey("min_importance")
                ? ((Number) kwargs.get("min_importance")).doubleValue()
                : config.getDefaultMinImportance();

        if (limit <= 0) limit = config.getDefaultRetrievalLimit();

        // 使用混合检索
        return retriever.retrieve(query, limit, List.of(MemoryType.WORKING), minImportance);
    }
}
