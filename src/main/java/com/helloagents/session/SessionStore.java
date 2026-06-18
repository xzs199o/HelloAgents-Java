package com.helloagents.session;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import lombok.Data;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 会话持久化存储。
 * <p>
 * 对应 Python: {@code hello_agents/core/session_store.py SessionStore}
 * <p>
 * 功能：
 * <ul>
 *   <li>保存会话到 JSON 文件（原子写入）</li>
 *   <li>从文件恢复会话</li>
 *   <li>会话列表管理</li>
 * </ul>
 */
@Data
public class SessionStore {

    private static final Logger log = LoggerFactory.getLogger(SessionStore.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private final Path sessionDir;

    public SessionStore(String sessionDir) {
        this.sessionDir = Paths.get(sessionDir);
        try {
            Files.createDirectories(this.sessionDir);
        } catch (IOException e) {
            log.warn("无法创建会话目录: {}", sessionDir);
        }
    }

    private String generateSessionId() {
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        String uniqueSuffix = UUID.randomUUID().toString().substring(0, 8);
        return "s-" + timestamp + "-" + uniqueSuffix;
    }

    /**
     * 保存会话。
     *
     * @param agentConfig    Agent 配置信息
     * @param history        消息历史列表
     * @param toolSchemaHash 工具 Schema 哈希值
     * @param metadata       会话元数据
     * @return 保存的文件路径
     */
    public String save(Map<String, Object> agentConfig,
                       List<Map<String, Object>> history,
                       String toolSchemaHash,
                       Map<String, Object> metadata) {
        return save(agentConfig, history, toolSchemaHash, new HashMap<>(), metadata, null);
    }

    /**
     * 保存会话（完整参数）。
     *
     * @param agentConfig    Agent 配置信息
     * @param history        消息历史列表
     * @param toolSchemaHash 工具 Schema 哈希值
     * @param readCache      Read 工具的元数据缓存
     * @param metadata       会话元数据
     * @param sessionName    自定义会话名称（可选）
     * @return 保存的文件路径
     */
    public String save(Map<String, Object> agentConfig,
                       List<Map<String, Object>> history,
                       String toolSchemaHash,
                       Map<String, Object> readCache,
                       Map<String, Object> metadata,
                       String sessionName) {

        String sessionId = generateSessionId();

        Map<String, Object> sessionData = new LinkedHashMap<>();
        sessionData.put("session_id", sessionId);
        sessionData.put("created_at", LocalDateTime.now().toString());
        sessionData.put("agent_config", agentConfig);
        sessionData.put("history", history);
        sessionData.put("tool_schema_hash", toolSchemaHash);
        sessionData.put("read_cache", readCache);
        sessionData.put("metadata", metadata);

        String filename;
        if (sessionName != null && !sessionName.isBlank()) {
            filename = sessionName + ".json";
        } else {
            filename = "session-" + sessionId + ".json";
        }

        Path filePath = sessionDir.resolve(filename);

        try {
            // 原子写入
            Path tempFile = Files.createTempFile(sessionDir, "session_", ".tmp");
            OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValue(tempFile.toFile(), sessionData);
            Files.move(tempFile, filePath, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            log.info("✅ 会话已保存: {}", filePath);
            return filePath.toString();
        } catch (IOException e) {
            log.error("❌ 会话保存失败: {}", e.getMessage());
            throw new RuntimeException("会话保存失败", e);
        }
    }

    /**
     * 加载会话。
     *
     * @param filePath 会话文件路径
     * @return 会话数据
     */
    public Map<String, Object> load(String filePath) {
        try {
            String content = Files.readString(Paths.get(filePath));
            return OBJECT_MAPPER.readValue(content, new TypeReference<>() {});
        } catch (IOException e) {
            log.error("❌ 会话加载失败: {}", e.getMessage());
            throw new RuntimeException("会话加载失败", e);
        }
    }

    /**
     * 列出所有会话。
     *
     * @return 会话信息列表
     */
    public List<Map<String, Object>> listSessions() {
        List<Map<String, Object>> sessions = new ArrayList<>();
        try (var files = Files.list(sessionDir)) {
            files.filter(p -> p.toString().endsWith(".json"))
                    .forEach(p -> {
                        try {
                            Map<String, Object> data = load(p.toString());
                            Map<String, Object> info = new LinkedHashMap<>();
                            info.put("filename", p.getFileName().toString());
                            info.put("filepath", p.toString());
                            info.put("session_id", data.get("session_id"));
                            info.put("created_at", data.get("created_at"));
                            info.put("metadata", data.get("metadata"));
                            sessions.add(info);
                        } catch (Exception e) {
                            log.warn("无法读取会话文件: {}", p);
                        }
                    });
        } catch (IOException e) {
            log.warn("无法列出会话: {}", e.getMessage());
        }
        return sessions;
    }

    /**
     * 删除会话。
     *
     * @param sessionName 会话名称
     */
    public void delete(String sessionName) {
        Path filePath = sessionDir.resolve(sessionName + ".json");
        try {
            Files.deleteIfExists(filePath);
            log.info("🗑️ 会话已删除: {}", filePath);
        } catch (IOException e) {
            log.warn("删除会话失败: {}", e.getMessage());
        }
    }
}
