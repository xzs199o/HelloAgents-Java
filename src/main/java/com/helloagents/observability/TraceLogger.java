package com.helloagents.observability;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import lombok.Data;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 双格式 Trace 记录器 — JSONL + HTML。
 * <p>
 * 对应 Python: {@code hello_agents/observability/trace_logger.py TraceLogger}
 * <p>
 * 输出格式：
 * <ul>
 *   <li>JSONL: 机器可读，流式追加</li>
 *   <li>HTML: 人类可读，可视化界面</li>
 * </ul>
 */
@Data
public class TraceLogger {

    private static final Logger log = LoggerFactory.getLogger(TraceLogger.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private final Path outputDir;
    private final boolean sanitize;
    private final String sessionId;
    private final List<Map<String, Object>> events = new ArrayList<>();
    private final Path jsonlPath;
    private PrintWriter jsonlWriter;

    public TraceLogger(String outputDir) {
        this(outputDir, true);
    }

    public TraceLogger(String outputDir, boolean sanitize) {
        this.outputDir = Paths.get(outputDir);
        this.sanitize = sanitize;
        this.sessionId = generateSessionId();

        try {
            Files.createDirectories(this.outputDir);
        } catch (IOException e) {
            log.warn("无法创建 Trace 目录: {}", outputDir);
        }

        this.jsonlPath = this.outputDir.resolve("trace-" + sessionId + ".jsonl");
        try {
            this.jsonlWriter = new PrintWriter(new FileWriter(jsonlPath.toFile(), true));
        } catch (IOException e) {
            log.warn("无法创建 JSONL 文件: {}", jsonlPath);
        }

        log.info("📝 TraceLogger 初始化: sessionId={}, dir={}", sessionId, outputDir);
    }

    private String generateSessionId() {
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        String randomSuffix = UUID.randomUUID().toString().substring(0, 4);
        return "s-" + timestamp + "-" + randomSuffix;
    }

    /**
     * 记录事件。
     *
     * @param event   事件类型（session_start, tool_call, tool_result 等）
     * @param payload 事件数据
     */
    public void logEvent(String event, Map<String, Object> payload) {
        logEvent(event, payload, null);
    }

    /**
     * 记录事件（带步骤序号）。
     *
     * @param event   事件类型
     * @param payload 事件数据
     * @param step    ReAct 循环的步骤序号（可选）
     */
    public void logEvent(String event, Map<String, Object> payload, Integer step) {
        Map<String, Object> eventObj = new LinkedHashMap<>();
        eventObj.put("ts", LocalDateTime.now().toString());
        eventObj.put("session_id", sessionId);
        eventObj.put("step", step);
        eventObj.put("event", event);

        // 脱敏处理
        Map<String, Object> safePayload = sanitize ? sanitizePayload(payload) : payload;
        eventObj.put("payload", safePayload);

        // 缓存事件
        events.add(eventObj);

        // 写入 JSONL
        writeJsonl(eventObj);
    }

    /**
     * 完成记录，生成最终文件。
     */
    public void finalizeLog() {
        // 关闭 JSONL writer
        if (jsonlWriter != null) {
            jsonlWriter.close();
            jsonlWriter = null;
        }

        // 生成 HTML 文件（简化版）
        try {
            Path htmlPath = outputDir.resolve("trace-" + sessionId + ".html");
            try (PrintWriter writer = new PrintWriter(Files.newBufferedWriter(htmlPath))) {
                writer.println("<html><head><meta charset='UTF-8'>");
                writer.println("<title>Trace: " + sessionId + "</title>");
                writer.println("<style>body{font-family:sans-serif;padding:20px;background:#f5f5f5}");
                writer.println(".event{margin:10px 0;padding:10px;border-radius:5px;background:#fff;box-shadow:0 1px 3px rgba(0,0,0,0.1)}");
                writer.println(".event-type{font-weight:bold;color:#333}.step{color:#666;font-size:0.9em}");
                writer.println("pre{background:#f8f8f8;padding:10px;overflow-x:auto}</style></head><body>");
                writer.println("<h1>Trace: " + sessionId + "</h1>");
                writer.println("<p>Total events: " + events.size() + "</p>");

                for (Map<String, Object> evt : events) {
                    writer.println("<div class='event'>");
                    writer.println("<span class='event-type'>" + evt.get("event") + "</span>");
                    if (evt.get("step") != null) {
                        writer.println("<span class='step'> [Step " + evt.get("step") + "]</span>");
                    }
                    writer.println("<pre>" + escapeHtml(OBJECT_MAPPER.writerWithDefaultPrettyPrinter()
                            .writeValueAsString(evt.get("payload"))) + "</pre>");
                    writer.println("</div>");
                }

                writer.println("</body></html>");
            }
            log.info("✅ Trace 文件已生成: {}", htmlPath);
        } catch (IOException e) {
            log.warn("无法生成 HTML 文件: {}", e.getMessage());
        }
    }

    private void writeJsonl(Map<String, Object> eventObj) {
        if (jsonlWriter != null) {
            try {
                jsonlWriter.println(OBJECT_MAPPER.writeValueAsString(eventObj));
                jsonlWriter.flush();
            } catch (JsonProcessingException e) {
                log.warn("JSONL 写入失败: {}", e.getMessage());
            }
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> sanitizePayload(Map<String, Object> payload) {
        Map<String, Object> safe = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : payload.entrySet()) {
            Object value = entry.getValue();
            if (value instanceof String str) {
                // 脱敏 API 密钥
                if (entry.getKey().toLowerCase().contains("key")
                        || entry.getKey().toLowerCase().contains("secret")
                        || entry.getKey().toLowerCase().contains("token")) {
                    safe.put(entry.getKey(), "***REDACTED***");
                } else {
                    safe.put(entry.getKey(), str);
                }
            } else if (value instanceof Map) {
                safe.put(entry.getKey(), sanitizePayload((Map<String, Object>) value));
            } else {
                safe.put(entry.getKey(), value);
            }
        }
        return safe;
    }

    private String escapeHtml(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }

    public String getSessionId() { return sessionId; }
    public List<Map<String, Object>> getEvents() { return events; }
}
