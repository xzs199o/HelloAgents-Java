package com.helloagents.repository;

import com.helloagents.memory.MemoryItem;
import com.helloagents.repository.mapper.EpisodeMapper;
import com.helloagents.memory.storage.DocumentStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * MySQL 文档存储 — 基于 MyBatis-Plus 实现 DocumentStore 接口。
 * <p>
 * 替换原有的 SQLiteDocumentStore，使用工业界标准的 MySQL + MyBatis。
 * 数据表由 MyBatis-Plus 自动创建（通过 ddl-auto: update）。
 */
public class MySQLDocumentStore implements DocumentStore {

    private static final Logger log = LoggerFactory.getLogger(MySQLDocumentStore.class);

    private final EpisodeMapper episodeMapper;

    public MySQLDocumentStore(EpisodeMapper episodeMapper) {
        this.episodeMapper = episodeMapper;
    }

    @Override
    public void initialize() {
        log.info("🗄️ MySQL 文档存储已就绪 (episodes 表由 MyBatis-Plus 自动管理)");
    }

    @Override
    public void save(String collection, String id, Map<String, Object> data) {
        if (!"episodes".equals(collection)) {
            log.warn("不支持的集合: {}", collection);
            return;
        }

        EpisodeEntity entity = new EpisodeEntity();
        entity.setId(id);
        entity.setContent(data.containsKey("content") ? String.valueOf(data.get("content")) : "");
        entity.setImportance(data.containsKey("importance")
                ? Double.parseDouble(data.get("importance").toString()) : 0.5);
        entity.setSessionId(data.containsKey("session_id") ? String.valueOf(data.get("session_id")) : null);
        entity.setTimestamp(data.containsKey("timestamp") ? String.valueOf(data.get("timestamp")) : null);
        entity.setMetadata(data.containsKey("metadata") ? String.valueOf(data.get("metadata")) : "{}");
        entity.setCreatedAt(LocalDateTime.now());

        episodeMapper.insertOrUpdate(entity);
    }

    @Override
    public Optional<Map<String, Object>> getById(String collection, String id) {
        if (!"episodes".equals(collection)) return Optional.empty();

        EpisodeEntity entity = episodeMapper.selectById(id);
        if (entity == null) return Optional.empty();

        return Optional.of(entityToMap(entity));
    }

    @Override
    public List<Map<String, Object>> query(String collection, Map<String, Object> filters,
                                           int limit, String orderBy, boolean desc) {
        if (!"episodes".equals(collection)) return List.of();

        var queryWrapper = new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<EpisodeEntity>();

        if (filters != null) {
            filters.forEach((key, value) -> {
                if (value != null) {
                    queryWrapper.eq(switchKey(key), value);
                }
            });
        }

        if (orderBy != null && !orderBy.isBlank()) {
            queryWrapper.orderBy(true, !desc, switchKey(orderBy));
        }

        queryWrapper.last("LIMIT " + Math.max(limit, 1));

        List<EpisodeEntity> entities = episodeMapper.selectList(queryWrapper);
        return entities.stream().map(this::entityToMap).collect(Collectors.toList());
    }

    @Override
    public boolean delete(String collection, String id) {
        if (!"episodes".equals(collection)) return false;
        return episodeMapper.deleteById(id) > 0;
    }

    private String switchKey(String key) {
        return switch (key) {
            case "session_id", "sessionId" -> "session_id";
            case "created_at", "createdAt" -> "created_at";
            default -> key;
        };
    }

    private Map<String, Object> entityToMap(EpisodeEntity entity) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", entity.getId());
        map.put("content", entity.getContent());
        map.put("importance", entity.getImportance());
        map.put("session_id", entity.getSessionId());
        map.put("timestamp", entity.getTimestamp());
        map.put("metadata", entity.getMetadata());
        map.put("created_at", entity.getCreatedAt() != null ? entity.getCreatedAt().toString() : null);
        return map;
    }
}
