package com.helloagents.memory.storage;

import java.util.List;
import java.util.Map;

/**
 * 向量存储接口 — 高性能语义检索。
 * <p>
 * 对应 Python: {@code hello_agents/memory/stores/vector_store.py VectorStore}
 */
public interface VectorStore {

    /**
     * 创建集合（如果不存在）。
     */
    void ensureCollection();

    /**
     * 插入或更新向量。
     *
     * @param id      向量 ID（对应 memory_id）
     * @param vector  向量数据
     * @param payload 附加元数据
     */
    void upsert(String id, float[] vector, Map<String, Object> payload);

    /**
     * 批量插入向量。
     */
    void upsertBatch(List<VectorRecord> records);

    /**
     * 相似度搜索。
     *
     * @param queryVector 查询向量
     * @param limit       返回数量上限
     * @param filter      过滤条件（可选）
     * @return 按相似度降序的结果列表
     */
    List<ScoredVector> search(float[] queryVector, int limit, Map<String, Object> filter);

    /**
     * 根据 ID 删除向量。
     */
    boolean delete(String id);

    /**
     * 获取集合名称。
     */
    String getCollectionName();

    /**
     * 向量记录。
     */
    record VectorRecord(String id, float[] vector, Map<String, Object> payload) {}

    /**
     * 带得分的搜索结果。
     */
    record ScoredVector(String id, float score, Map<String, Object> payload) {}
}
