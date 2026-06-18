package com.helloagents.memory.type;

import com.helloagents.memory.MemoryItem;
import com.helloagents.memory.config.MemoryConfig;
import com.helloagents.memory.embedding.EmbeddingService;
import com.helloagents.memory.retriever.MemoryRetriever;
import com.helloagents.memory.store.MemoryStore;

import java.util.List;
import java.util.Map;

/**
 * 记忆类型基类 — 所有记忆类型的抽象接口。
 * <p>
 * 对应 Python: {@code hello_agents/memory/types/base.py BaseMemory}
 */
public abstract class BaseMemory {

    protected final MemoryConfig config;
    protected final MemoryStore store;
    protected final MemoryRetriever retriever;
    protected final EmbeddingService embeddingService;

    protected BaseMemory(MemoryConfig config, MemoryStore store) {
        this(config, store, null);
    }

    protected BaseMemory(MemoryConfig config, MemoryStore store, EmbeddingService embeddingService) {
        this.config = config;
        this.store = store;
        this.embeddingService = embeddingService;
        this.retriever = new MemoryRetriever(store, config, embeddingService);
    }

    /**
     * 添加记忆。
     */
    public abstract String add(MemoryItem item);

    /**
     * 检索记忆。
     */
    public abstract List<MemoryItem> retrieve(String query, int limit, Map<String, Object> kwargs);

    /**
     * 获取类型名称。
     */
    public abstract String getTypeName();
}
