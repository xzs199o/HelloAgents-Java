package com.helloagents.memory.storage;

import com.helloagents.memory.MemoryItem;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 图存储接口 — 知识图谱管理。
 * <p>
 * 对应 Python: {@code hello_agents/memory/stores/graph_store.py GraphStore}
 * <p>
 * 用于 SemanticMemory，存储实体节点和关系。
 */
public interface GraphStore {

    /**
     * 保存记忆节点。
     */
    void saveMemoryNode(String memoryId, String content, double importance, Map<String, Object> metadata);

    /**
     * 保存实体节点。
     */
    void saveEntity(String entityId, String name, String type);

    /**
     * 保存实体关系。
     *
     * @param sourceId   源实体 ID
     * @param targetId   目标实体 ID
     * @param relationType 关系类型
     * @param memoryId   关联的记忆 ID
     */
    void saveRelation(String sourceId, String targetId, String relationType, String memoryId);

    /**
     * 创建记忆节点到实体的关联。
     */
    void linkMemoryToEntity(String memoryId, String entityId);

    /**
     * 根据实体名称查找关联的记忆。
     *
     * @param entityNames 实体名称集合
     * @param limit       返回上限
     * @return 关联的记忆项列表
     */
    List<MemoryItem> findRelatedMemories(Set<String> entityNames, int limit);

    /**
     * 初始化存储。
     */
    void initialize();
}
