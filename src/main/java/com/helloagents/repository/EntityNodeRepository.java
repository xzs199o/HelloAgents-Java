package com.helloagents.repository;

import org.springframework.data.neo4j.repository.Neo4jRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Entity 节点仓库 — Spring Data Neo4j。
 */
@Repository
public interface EntityNodeRepository extends Neo4jRepository<EntityNodeEntity, String> {

    Optional<EntityNodeEntity> findByName(String name);
}
