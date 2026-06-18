package com.helloagents.repository;

import lombok.Data;
import org.springframework.data.neo4j.core.schema.RelationshipId;
import org.springframework.data.neo4j.core.schema.RelationshipProperties;
import org.springframework.data.neo4j.core.schema.TargetNode;

/**
 * 实体间关系属性 — Spring Data Neo4j 关系实体。
 */
@Data
@RelationshipProperties
public class RelatedEntity {

    @RelationshipId
    private Long id;

    private String type;

    private String memoryId;

    @TargetNode
    private EntityNodeEntity target;

    public RelatedEntity() {}

    public RelatedEntity(String type, String memoryId, EntityNodeEntity target) {
        this.type = type;
        this.memoryId = memoryId;
        this.target = target;
    }
}
