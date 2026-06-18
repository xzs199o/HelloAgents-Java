package com.helloagents.repository;

import com.helloagents.memory.MemoryItem;
import com.helloagents.memory.MemoryType;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helloagents.repository.MemoryNodeRepository;
import com.helloagents.repository.EntityNodeRepository;
import com.helloagents.memory.storage.GraphStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Spring Data Neo4j 图存储 — 工业级 Neo4j ORM 实现。
 * <p>
 * 替换原有的原始驱动 Neo4jGraphStore，使用 Spring Data Neo4j 标准方式。
 */
public class SpringDataNeo4jGraphStore implements GraphStore {

    private static final Logger log = LoggerFactory.getLogger(SpringDataNeo4jGraphStore.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final MemoryNodeRepository memoryNodeRepo;
    private final EntityNodeRepository entityNodeRepo;

    public SpringDataNeo4jGraphStore(MemoryNodeRepository memoryNodeRepo,
                                      EntityNodeRepository entityNodeRepo) {
        this.memoryNodeRepo = memoryNodeRepo;
        this.entityNodeRepo = entityNodeRepo;
    }

    @Override
    public void initialize() {
        log.info("🔗 Spring Data Neo4j 图存储已就绪");
    }

    @Override
    public void saveMemoryNode(String memoryId, String content, double importance, Map<String, Object> metadata) {
        String metadataJson = "{}";
        if (metadata != null && !metadata.isEmpty()) {
            try {
                metadataJson = OBJECT_MAPPER.writeValueAsString(metadata);
            } catch (JsonProcessingException e) {
                log.warn("metadata 序列化失败: {}", e.getMessage());
            }
        }
        MemoryNodeEntity node = new MemoryNodeEntity(memoryId, content, importance, metadataJson);
        memoryNodeRepo.save(node);
    }

    @Override
    public void saveEntity(String entityId, String name, String type) {
        EntityNodeEntity entity = new EntityNodeEntity(entityId, name, type);
        entityNodeRepo.save(entity);
    }

    @Override
    public void saveRelation(String sourceId, String targetId, String relationType, String memoryId) {
        Optional<EntityNodeEntity> sourceOpt = entityNodeRepo.findById(sourceId);
        Optional<EntityNodeEntity> targetOpt = entityNodeRepo.findById(targetId);
        if (sourceOpt.isEmpty() || targetOpt.isEmpty()) {
            log.warn("保存关系失败: 实体不存在 {} → {}", sourceId, targetId);
            return;
        }

        EntityNodeEntity source = sourceOpt.get();
        source.getRelatedEntities().add(new RelatedEntity(relationType, memoryId, targetOpt.get()));
        entityNodeRepo.save(source);
    }

    @Override
    public void linkMemoryToEntity(String memoryId, String entityId) {
        Optional<MemoryNodeEntity> memOpt = memoryNodeRepo.findById(memoryId);
        Optional<EntityNodeEntity> entOpt = entityNodeRepo.findById(entityId);
        if (memOpt.isEmpty() || entOpt.isEmpty()) return;

        MemoryNodeEntity mem = memOpt.get();
        mem.getEntities().add(entOpt.get());
        memoryNodeRepo.save(mem);
    }

    @Override
    public List<MemoryItem> findRelatedMemories(Set<String> entityNames, int limit) {
        if (entityNames == null || entityNames.isEmpty()) return List.of();

        List<MemoryNodeEntity> nodes = memoryNodeRepo.findMemoriesByEntityNames(
                new ArrayList<>(entityNames), limit);

        return nodes.stream()
                .map(n -> {
                    Map<String, Object> meta = new LinkedHashMap<>();
                    if (n.getMetadata() != null && !n.getMetadata().isEmpty() && !"{}".equals(n.getMetadata())) {
                        try {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> parsed = OBJECT_MAPPER.readValue(n.getMetadata(), Map.class);
                            meta.putAll(parsed);
                        } catch (JsonProcessingException e) {
                            log.warn("metadata 反序列化失败: {}", e.getMessage());
                        }
                    }
                    return MemoryItem.builder()
                            .id(n.getId())
                            .content(n.getContent() != null ? n.getContent() : "")
                            .memoryType(MemoryType.SEMANTIC)
                            .importance(n.getImportance() != null ? n.getImportance() : 0.5)
                            .metadata(meta)
                            .build();
                })
                .collect(Collectors.toList());
    }
}
