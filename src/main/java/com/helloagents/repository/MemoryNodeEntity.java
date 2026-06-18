package com.helloagents.repository;

import lombok.Data;
import org.springframework.data.neo4j.core.schema.Id;
import org.springframework.data.neo4j.core.schema.Node;
import org.springframework.data.neo4j.core.schema.Property;
import org.springframework.data.neo4j.core.schema.Relationship;

import java.util.ArrayList;
import java.util.List;

/**
 * Neo4j 记忆节点实体 — Spring Data Neo4j 注解映射。
 */
@Node("Memory")
@Data
public class MemoryNodeEntity {

    @Id
    private String id;

    @Property("content")
    private String content;

    @Property("importance")
    private Double importance;

    /** 元数据（JSON 字符串，存储额外的键值信息） */
    @Property("metadata")
    private String metadata;

    @Relationship(type = "CONTAINS_ENTITY", direction = Relationship.Direction.OUTGOING)
    private List<EntityNodeEntity> entities = new ArrayList<>();

    public MemoryNodeEntity() {}

    public MemoryNodeEntity(String id, String content, double importance) {
        this.id = id;
        this.content = content;
        this.importance = importance;
        this.metadata = "{}";
    }

    public MemoryNodeEntity(String id, String content, double importance, String metadata) {
        this.id = id;
        this.content = content;
        this.importance = importance;
        this.metadata = metadata != null ? metadata : "{}";
    }
}
