package com.helloagents.repository;

import lombok.Data;
import org.springframework.data.neo4j.core.schema.Id;
import org.springframework.data.neo4j.core.schema.Node;
import org.springframework.data.neo4j.core.schema.Property;
import org.springframework.data.neo4j.core.schema.Relationship;

import java.util.ArrayList;
import java.util.List;

/**
 * Neo4j 实体节点 — Spring Data Neo4j 注解映射。
 */
@Data
@Node("Entity")
public class EntityNodeEntity {

    @Id
    private String id;

    @Property("name")
    private String name;

    @Property("type")
    private String type;

    @Relationship(type = "RELATED", direction = Relationship.Direction.OUTGOING)
    private List<RelatedEntity> relatedEntities = new ArrayList<>();

    public EntityNodeEntity() {}

    public EntityNodeEntity(String id, String name, String type) {
        this.id = id;
        this.name = name;
        this.type = type;
    }
}
