package com.helloagents.memory.storage;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 文档存储接口 — 结构化数据的持久化存储。
 * <p>
 * 对应 Python: {@code hello_agents/memory/stores/doc_store.py DocumentStore}
 * <p>
 * 用于 EpisodicMemory 存储事件的结构化字段（时间、会话等）。
 */
public interface DocumentStore {

    /**
     * 保存一条记录。
     *
     * @param collection 集合/表名
     * @param id         记录 ID
     * @param data       数据字段
     */
    void save(String collection, String id, Map<String, Object> data);

    /**
     * 根据 ID 获取记录。
     */
    Optional<Map<String, Object>> getById(String collection, String id);

    /**
     * 查询记录。
     *
     * @param collection 集合/表名
     * @param filters    过滤条件
     * @param limit      返回上限
     * @param orderBy    排序字段（可选）
     * @param desc       是否降序
     * @return 匹配的记录列表
     */
    List<Map<String, Object>> query(String collection, Map<String, Object> filters,
                                    int limit, String orderBy, boolean desc);

    /**
     * 删除记录。
     */
    boolean delete(String collection, String id);

    /**
     * 初始化存储（创建表等）。
     */
    void initialize();
}
