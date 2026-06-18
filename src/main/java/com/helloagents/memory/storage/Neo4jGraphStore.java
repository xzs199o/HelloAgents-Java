package com.helloagents.memory.storage;

import com.helloagents.memory.MemoryItem;
import com.helloagents.memory.MemoryType;
import org.neo4j.driver.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Neo4j 图存储 — 通过 Bolt 协议操作 Neo4j 知识图谱。
 * <p>
 * 对应 Python: {@code hello_agents/memory/stores/neo4j_store.py Neo4jGraphStore}
 * <p>
 * 用于 SemanticMemory，存储实体、关系及其与记忆的关联。
 */
public class Neo4jGraphStore implements GraphStore {

    private static final Logger log = LoggerFactory.getLogger(Neo4jGraphStore.class);

    private final String uri;
    private final String username;
    private final String password;
    private final String database;
    private Driver driver;

    public Neo4jGraphStore() {
        this("bolt://localhost:7687", "neo4j", "hello-agents-password", "neo4j");
    }

    public Neo4jGraphStore(String uri, String username, String password, String database) {
        this.uri = uri;
        this.username = username;
        this.password = password;
        this.database = database;
    }

    @Override
    public void initialize() {
        try {
            driver = GraphDatabase.driver(uri, AuthTokens.basic(username, password));
            driver.verifyConnectivity();
            log.info("🔗 Neo4j 连接成功: {}", uri);

            // 创建约束（如果不存在）
            try (Session session = driver.session(SessionConfig.forDatabase(database))) {
                session.run("CREATE CONSTRAINT IF NOT EXISTS FOR (m:Memory) REQUIRE m.id IS UNIQUE");
                session.run("CREATE CONSTRAINT IF NOT EXISTS FOR (e:Entity) REQUIRE e.id IS UNIQUE");
            }

        } catch (Exception e) {
            log.error("❌ Neo4j 连接失败: {}", e.getMessage());
        }
    }

    @Override
    public void saveMemoryNode(String memoryId, String content, double importance, Map<String, Object> metadata) {
        try (Session session = driver.session(SessionConfig.forDatabase(database))) {
            session.run(
                    "MERGE (m:Memory {id: $id}) " +
                    "SET m.content = $content, m.importance = $importance, " +
                    "    m.created_at = datetime()",
                    Values.parameters("id", memoryId, "content", content, "importance", importance));
        } catch (Exception e) {
            log.warn("Neo4j saveMemoryNode 失败: {}", e.getMessage());
        }
    }

    @Override
    public void saveEntity(String entityId, String name, String type) {
        try (Session session = driver.session(SessionConfig.forDatabase(database))) {
            session.run(
                    "MERGE (e:Entity {id: $id}) " +
                    "SET e.name = $name, e.type = $type",
                    Values.parameters("id", entityId, "name", name, "type", type));
        } catch (Exception e) {
            log.warn("Neo4j saveEntity 失败: {}", e.getMessage());
        }
    }

    @Override
    public void saveRelation(String sourceId, String targetId, String relationType, String memoryId) {
        try (Session session = driver.session(SessionConfig.forDatabase(database))) {
            session.run(
                    "MATCH (s:Entity {id: $sourceId}) " +
                    "MATCH (t:Entity {id: $targetId}) " +
                    "MERGE (s)-[r:RELATED {type: $relationType}]->(t) " +
                    "SET r.memory_id = $memoryId",
                    Values.parameters(
                            "sourceId", sourceId, "targetId", targetId,
                            "relationType", relationType, "memoryId", memoryId));
        } catch (Exception e) {
            log.warn("Neo4j saveRelation 失败: {}", e.getMessage());
        }
    }

    @Override
    public void linkMemoryToEntity(String memoryId, String entityId) {
        try (Session session = driver.session(SessionConfig.forDatabase(database))) {
            session.run(
                    "MATCH (m:Memory {id: $memoryId}) " +
                    "MATCH (e:Entity {id: $entityId}) " +
                    "MERGE (m)-[:CONTAINS_ENTITY]->(e)",
                    Values.parameters("memoryId", memoryId, "entityId", entityId));
        } catch (Exception e) {
            log.warn("Neo4j linkMemoryToEntity 失败: {}", e.getMessage());
        }
    }

    @Override
    public List<MemoryItem> findRelatedMemories(Set<String> entityNames, int limit) {
        List<MemoryItem> results = new ArrayList<>();
        if (entityNames == null || entityNames.isEmpty()) return results;

        try (Session session = driver.session(SessionConfig.forDatabase(database))) {
            String query =
                    "MATCH (m:Memory)-[:CONTAINS_ENTITY]->(e:Entity) " +
                    "WHERE e.name IN $names " +
                    "RETURN DISTINCT m.id AS id, m.content AS content, m.importance AS importance " +
                    "ORDER BY m.importance DESC " +
                    "LIMIT $limit";

            var result = session.run(query,
                    Values.parameters("names", new ArrayList<>(entityNames), "limit", limit));

            while (result.hasNext()) {
                var record = result.next();
                String id = record.get("id").asString();
                String content = record.get("content").asString();
                double importance = record.get("importance").asDouble();

                results.add(MemoryItem.builder()
                        .id(id)
                        .content(content)
                        .memoryType(MemoryType.SEMANTIC)
                        .importance(importance)
                        .build());
            }

        } catch (Exception e) {
            log.warn("Neo4j findRelatedMemories 失败: {}", e.getMessage());
        }

        return results;
    }
}
