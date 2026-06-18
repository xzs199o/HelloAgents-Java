package com.helloagents.repository;

import org.springframework.data.neo4j.repository.Neo4jRepository;
import org.springframework.data.neo4j.repository.query.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Memory 节点仓库 — Spring Data Neo4j。
 */
@Repository
public interface MemoryNodeRepository extends Neo4jRepository<MemoryNodeEntity, String> {

    /**
     * 通过实体名称查找关联的记忆。
     */
    @Query("MATCH (m:Memory)-[:CONTAINS_ENTITY]->(e:Entity) " +
           "WHERE e.name IN $entityNames " +
           "RETURN DISTINCT m " +
           "ORDER BY m.importance DESC LIMIT $limit")
    List<MemoryNodeEntity> findMemoriesByEntityNames(List<String> entityNames, int limit);
}
