package com.helloagents.memory.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.*;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * SQLite 文档存储 — 基于 SQLite 的结构化持久化。
 * <p>
 * 对应 Python: {@code hello_agents/memory/stores/doc_store.py SQLiteDocumentStore}
 * <p>
 * 用于 EpisodicMemory，存储事件的结构化数据。
 * 文件存储在项目根目录的 memory.db 中。
 */
public class SQLiteDocumentStore implements DocumentStore {

    private static final Logger log = LoggerFactory.getLogger(SQLiteDocumentStore.class);

    private final String dbPath;
    private Connection connection;

    public SQLiteDocumentStore() {
        this("memory.db");
    }

    public SQLiteDocumentStore(String dbPath) {
        this.dbPath = dbPath;
    }

    @Override
    public void initialize() {
        try {
            connection = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
            log.info("🗄️ SQLite 连接成功: {}", dbPath);
        } catch (SQLException e) {
            log.error("❌ SQLite 连接失败: {}", e.getMessage());
        }
    }

    @Override
    public void save(String collection, String id, Map<String, Object> data) {
        try {
            ensureTable(collection);

            // 构建 INSERT OR REPLACE 语句
            Map<String, Object> fullData = new LinkedHashMap<>(data);
            fullData.putIfAbsent("id", id);
            fullData.putIfAbsent("updated_at", Instant.now().toString());

            String columns = String.join(", ", fullData.keySet());
            String placeholders = fullData.keySet().stream()
                    .map(k -> "?").collect(Collectors.joining(", "));

            String sql = "INSERT OR REPLACE INTO " + collection
                    + " (" + columns + ") VALUES (" + placeholders + ")";

            try (PreparedStatement stmt = connection.prepareStatement(sql)) {
                int idx = 1;
                for (Object value : fullData.values()) {
                    stmt.setString(idx++, value != null ? value.toString() : "");
                }
                stmt.executeUpdate();
            }

        } catch (SQLException e) {
            log.warn("SQLite save 失败: {}", e.getMessage());
        }
    }

    @Override
    public Optional<Map<String, Object>> getById(String collection, String id) {
        try {
            ensureTable(collection);
            String sql = "SELECT * FROM " + collection + " WHERE id = ?";

            try (PreparedStatement stmt = connection.prepareStatement(sql)) {
                stmt.setString(1, id);
                ResultSet rs = stmt.executeQuery();

                if (rs.next()) {
                    return Optional.of(rowToMap(rs));
                }
            }
        } catch (SQLException e) {
            log.warn("SQLite getById 失败: {}", e.getMessage());
        }
        return Optional.empty();
    }

    @Override
    public List<Map<String, Object>> query(String collection, Map<String, Object> filters,
                                           int limit, String orderBy, boolean desc) {
        List<Map<String, Object>> results = new ArrayList<>();
        try {
            ensureTable(collection);

            StringBuilder sql = new StringBuilder("SELECT * FROM ").append(collection).append(" WHERE 1=1");
            List<Object> params = new ArrayList<>();

            if (filters != null) {
                for (Map.Entry<String, Object> entry : filters.entrySet()) {
                    if (entry.getValue() != null) {
                        sql.append(" AND ").append(entry.getKey()).append(" = ?");
                        params.add(entry.getValue());
                    }
                }
            }

            if (orderBy != null && !orderBy.isBlank()) {
                sql.append(" ORDER BY ").append(orderBy);
                if (desc) sql.append(" DESC");
            }

            sql.append(" LIMIT ?");
            params.add(Math.max(limit, 1));

            try (PreparedStatement stmt = connection.prepareStatement(sql.toString())) {
                for (int i = 0; i < params.size(); i++) {
                    stmt.setString(i + 1, params.get(i).toString());
                }
                ResultSet rs = stmt.executeQuery();
                while (rs.next()) {
                    results.add(rowToMap(rs));
                }
            }

        } catch (SQLException e) {
            log.warn("SQLite query 失败: {}", e.getMessage());
        }
        return results;
    }

    @Override
    public boolean delete(String collection, String id) {
        try {
            ensureTable(collection);
            String sql = "DELETE FROM " + collection + " WHERE id = ?";
            try (PreparedStatement stmt = connection.prepareStatement(sql)) {
                stmt.setString(1, id);
                return stmt.executeUpdate() > 0;
            }
        } catch (SQLException e) {
            log.warn("SQLite delete 失败: {}", e.getMessage());
            return false;
        }
    }

    private void ensureTable(String collection) throws SQLException {
        // 自动创建表（如果不存在）
        String sql = "CREATE TABLE IF NOT EXISTS " + collection + " ("
                + "id TEXT PRIMARY KEY, "
                + "content TEXT, "
                + "importance REAL DEFAULT 0.5, "
                + "session_id TEXT, "
                + "timestamp TEXT, "
                + "metadata TEXT DEFAULT '{}', "
                + "updated_at TEXT DEFAULT (datetime('now'))"
                + ")";
        try (Statement stmt = connection.createStatement()) {
            stmt.execute(sql);
        }
    }

    private Map<String, Object> rowToMap(ResultSet rs) throws SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        ResultSetMetaData meta = rs.getMetaData();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            row.put(meta.getColumnName(i), rs.getString(i));
        }
        return row;
    }
}
