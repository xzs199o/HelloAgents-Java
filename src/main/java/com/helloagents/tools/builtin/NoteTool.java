package com.helloagents.tools.builtin;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.helloagents.tools.Tool;
import com.helloagents.tools.ToolErrorCode;
import com.helloagents.tools.ToolParameter;
import com.helloagents.tools.ToolResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * NoteTool — 为"长时程任务"提供的结构化外部记忆组件。
 * <p>
 * 对应 Python: {@code hello_agents/tools/builtin/note_tool.py NoteTool}
 * <p>
 * 以 Markdown 文件作为载体，头部使用 YAML 前置元数据记录关键信息，
 * 正文用于记录状态、结论、阻塞与行动项等内容。
 * <p>
 * 支持的操作：
 * <ul>
 *   <li><b>create</b> — 创建笔记</li>
 *   <li><b>read</b> — 读取笔记</li>
 *   <li><b>update</b> — 更新笔记</li>
 *   <li><b>search</b> — 搜索笔记</li>
 *   <li><b>list</b> — 列出笔记</li>
 *   <li><b>summary</b> — 笔记摘要统计</li>
 *   <li><b>delete</b> — 删除笔记</li>
 * </ul>
 */
public class NoteTool extends Tool {

    private static final Logger log = LoggerFactory.getLogger(NoteTool.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule());

    private static final DateTimeFormatter ID_FORMATTER =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");
    private static final String INDEX_FILE = "notes_index.json";

    // ==================== 笔记类型常量 ====================

    public static final String TYPE_TASK_STATE = "task_state";
    public static final String TYPE_CONCLUSION = "conclusion";
    public static final String TYPE_BLOCKER = "blocker";
    public static final String TYPE_ACTION = "action";
    public static final String TYPE_REFERENCE = "reference";
    public static final String TYPE_GENERAL = "general";

    /** 工作空间路径 */
    private final Path workspacePath;

    /** 索引文件路径 */
    private final Path indexPath;

    /** 笔记索引: note_id → metadata */
    private final Map<String, Map<String, Object>> index;

    // ==================== 构造方法 ====================

    public NoteTool(String workspace) {
        super("note",
                "笔记管理工具 — 以 Markdown 文件为载体，支持 YAML 前置元数据，"
                        + "提供长时程任务的结构化记录能力。"
                        + "操作: create(创建), read(读取), update(更新), "
                        + "search(搜索), list(列出), summary(统计), delete(删除)。",
                false);

        this.workspacePath = Paths.get(workspace);
        this.indexPath = workspacePath.resolve(INDEX_FILE);
        this.index = new LinkedHashMap<>();

        initWorkspace();
        loadIndex();
    }

    /**
     * 初始化工作空间目录。
     */
    private void initWorkspace() {
        try {
            Files.createDirectories(workspacePath);
        } catch (IOException e) {
            throw new RuntimeException("无法创建工作空间目录: " + workspacePath, e);
        }
    }

    // ==================== 参数定义 ====================

    @Override
    public List<ToolParameter> getParameters() {
        return List.of(
                new ToolParameter("action", "string",
                        "要执行的操作: create, read, update, search, list, summary, delete", true),
                new ToolParameter("title", "string", "笔记标题（create/update 操作需要）", false),
                new ToolParameter("content", "string", "笔记内容，Markdown 格式（create/update 操作需要）", false),
                new ToolParameter("note_type", "string",
                        "笔记类型: task_state, conclusion, blocker, action, reference, general（默认 general）", false),
                new ToolParameter("tags", "string", "标签列表，逗号分隔（可选）", false),
                new ToolParameter("note_id", "string", "笔记 ID（read/update/delete 操作需要）", false),
                new ToolParameter("query", "string", "搜索关键词（search 操作需要）", false),
                new ToolParameter("limit", "integer", "返回数量上限（默认 10）", false)
        );
    }

    // ==================== 入口：按 action 分发 ====================

    @Override
    public ToolResponse run(Map<String, Object> parameters) {
        String action = parameters.containsKey("action")
                ? String.valueOf(parameters.get("action"))
                : "";

        if (action.isBlank()) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM,
                    "缺少必要参数: action，支持: create, read, update, search, list, summary, delete");
        }

        try {
            return switch (action) {
                case "create" -> handleCreate(parameters);
                case "read" -> handleRead(parameters);
                case "update" -> handleUpdate(parameters);
                case "search" -> handleSearch(parameters);
                case "list" -> handleList(parameters);
                case "summary" -> handleSummary();
                case "delete" -> handleDelete(parameters);
                default -> ToolResponse.error(ToolErrorCode.INVALID_PARAM,
                        "不支持的操作: " + action + "，支持: create, read, update, search, list, summary, delete");
            };
        } catch (Exception e) {
            log.warn("[NoteTool] 执行操作失败: {}", e.getMessage());
            return ToolResponse.error(ToolErrorCode.EXECUTION_ERROR,
                    "❌ 执行笔记操作失败: " + e.getMessage());
        }
    }

    // ==================== 操作 1: create ====================

    /**
     * 创建笔记。
     * <p>
     * 参数:
     * <ul>
     *   <li>title — 笔记标题（必填）</li>
     *   <li>content — 笔记内容，Markdown 格式（必填）</li>
     *   <li>note_type — 笔记类型（默认 general）</li>
     *   <li>tags — 标签列表，逗号分隔（可选）</li>
     * </ul>
     */
    private ToolResponse handleCreate(Map<String, Object> params) {
        String title = String.valueOf(params.getOrDefault("title", ""));
        String content = String.valueOf(params.getOrDefault("content", ""));

        if (title.isBlank() || content.isBlank()) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM,
                    "缺少必要参数: title 和 content 为必填");
        }

        // 1. 生成唯一 ID
        String timestamp = LocalDateTime.now().format(ID_FORMATTER);
        String noteId = "note_" + timestamp + "_" + index.size();

        // 2. 解析可选参数
        String noteType = String.valueOf(params.getOrDefault("note_type", TYPE_GENERAL));
        String tagsStr = String.valueOf(params.getOrDefault("tags", ""));
        List<String> tags = tagsStr.isBlank() || "null".equals(tagsStr)
                ? List.of()
                : Arrays.stream(tagsStr.split(","))
                        .map(String::trim)
                        .filter(t -> !t.isEmpty())
                        .collect(Collectors.toList());

        // 3. 构建元数据
        String now = LocalDateTime.now().toString();
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("id", noteId);
        metadata.put("title", title);
        metadata.put("type", noteType);
        metadata.put("tags", tags);
        metadata.put("created_at", now);
        metadata.put("updated_at", now);

        // 4. 构建 Markdown 文件内容
        String mdContent = buildMarkdown(metadata, content);

        // 5. 保存文件
        try {
            Path filePath = workspacePath.resolve(noteId + ".md");
            Files.writeString(filePath, mdContent, StandardCharsets.UTF_8);

            // 6. 更新索引
            metadata.put("file_path", filePath.toString());
            index.put(noteId, metadata);
            saveIndex();

            String result = String.format(
                    "✅ 笔记创建成功\n- ID: %s\n- 标题: %s\n- 类型: %s\n- 标签: %s",
                    noteId, title, noteType, tags);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("note_id", noteId);
            data.put("metadata", metadata);

            return ToolResponse.success(result, data);

        } catch (IOException e) {
            return ToolResponse.error(ToolErrorCode.EXECUTION_ERROR,
                    "❌ 保存笔记文件失败: " + e.getMessage());
        }
    }

    // ==================== 操作 2: read ====================

    /**
     * 读取笔记。
     * <p>
     * 参数:
     * <ul>
     *   <li>note_id — 笔记 ID（必填）</li>
     * </ul>
     */
    private ToolResponse handleRead(Map<String, Object> params) {
        String noteId = String.valueOf(params.getOrDefault("note_id", ""));

        if (noteId.isBlank()) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "缺少必要参数: note_id");
        }

        if (!index.containsKey(noteId)) {
            return ToolResponse.error(ToolErrorCode.NOT_FOUND, "笔记不存在: " + noteId);
        }

        try {
            Map<String, Object> metadata = index.get(noteId);
            String filePath = String.valueOf(metadata.get("file_path"));
            String rawContent = Files.readString(Path.of(filePath), StandardCharsets.UTF_8);

            // 解析 YAML 前置元数据和正文
            NoteParts parts = parseMarkdown(rawContent);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("metadata", parts.metadata);
            data.put("content", parts.content);

            String result = String.format(
                    "📝 笔记: %s\n---\n%s\n---\n%s",
                    parts.metadata.getOrDefault("title", ""),
                    formatMetadata(parts.metadata),
                    parts.content
            );

            return ToolResponse.success(result, data);

        } catch (IOException e) {
            return ToolResponse.error(ToolErrorCode.EXECUTION_ERROR,
                    "❌ 读取笔记文件失败: " + e.getMessage());
        }
    }

    // ==================== 操作 3: update ====================

    /**
     * 更新笔记。
     * <p>
     * 参数:
     * <ul>
     *   <li>note_id — 笔记 ID（必填）</li>
     *   <li>title — 新标题（可选）</li>
     *   <li>content — 新内容（可选）</li>
     *   <li>note_type — 新类型（可选）</li>
     *   <li>tags — 新标签列表，逗号分隔（可选）</li>
     * </ul>
     */
    private ToolResponse handleUpdate(Map<String, Object> params) {
        String noteId = String.valueOf(params.getOrDefault("note_id", ""));

        if (noteId.isBlank()) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "缺少必要参数: note_id");
        }

        if (!index.containsKey(noteId)) {
            return ToolResponse.error(ToolErrorCode.NOT_FOUND, "笔记不存在: " + noteId);
        }

        try {
            // 1. 读取现有笔记
            Map<String, Object> metadata = index.get(noteId);
            String filePath = String.valueOf(metadata.get("file_path"));
            String rawContent = Files.readString(Path.of(filePath), StandardCharsets.UTF_8);
            NoteParts parts = parseMarkdown(rawContent);

            // 2. 更新字段
            if (params.containsKey("title")) {
                String title = String.valueOf(params.get("title"));
                if (!title.isBlank()) {
                    metadata.put("title", title);
                    parts.metadata.put("title", title);
                }
            }
            if (params.containsKey("note_type")) {
                String noteType = String.valueOf(params.get("note_type"));
                if (!noteType.isBlank()) {
                    metadata.put("type", noteType);
                    parts.metadata.put("type", noteType);
                }
            }
            if (params.containsKey("tags")) {
                String tagsStr = String.valueOf(params.get("tags"));
                List<String> tags = tagsStr.isBlank() || "null".equals(tagsStr)
                        ? List.of()
                        : Arrays.stream(tagsStr.split(","))
                                .map(String::trim)
                                .filter(t -> !t.isEmpty())
                                .collect(Collectors.toList());
                metadata.put("tags", tags);
                // tags 在 YAML 中用列表格式，单独处理
                parts.metadata.put("tags", tags);
            }
            if (params.containsKey("content")) {
                String content = String.valueOf(params.get("content"));
                if (!content.isBlank()) {
                    parts.content = content;
                }
            }

            // 3. 更新时间戳
            String now = LocalDateTime.now().toString();
            metadata.put("updated_at", now);
            parts.metadata.put("updated_at", now);

            // 4. 重新构建并保存
            String mdContent = buildMarkdown(parts.metadata, parts.content);
            Files.writeString(Path.of(filePath), mdContent, StandardCharsets.UTF_8);

            // 5. 更新索引
            index.put(noteId, metadata);
            saveIndex();

            String result = String.format("✅ 笔记已更新: %s", metadata.getOrDefault("title", ""));

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("note_id", noteId);
            data.put("metadata", metadata);

            return ToolResponse.success(result, data);

        } catch (IOException e) {
            return ToolResponse.error(ToolErrorCode.EXECUTION_ERROR,
                    "❌ 更新笔记失败: " + e.getMessage());
        }
    }

    // ==================== 操作 4: search ====================

    /**
     * 搜索笔记。
     * <p>
     * 参数:
     * <ul>
     *   <li>query — 搜索关键词（必填）</li>
     *   <li>note_type — 按类型过滤（可选）</li>
     *   <li>limit — 返回数量上限（默认 10）</li>
     * </ul>
     */
    private ToolResponse handleSearch(Map<String, Object> params) {
        String query = String.valueOf(params.getOrDefault("query", ""));
        String noteTypeFilter = String.valueOf(params.getOrDefault("note_type", ""));
        int limit = params.containsKey("limit")
                ? Integer.parseInt(String.valueOf(params.get("limit")))
                : 10;

        if (query.isBlank()) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "缺少必要参数: query");
        }

        String queryLower = query.toLowerCase();
        List<Map<String, Object>> results = new ArrayList<>();

        for (Map.Entry<String, Map<String, Object>> entry : index.entrySet()) {
            String noteId = entry.getKey();
            Map<String, Object> metadata = entry.getValue();

            // 类型过滤
            if (!noteTypeFilter.isBlank() && !"null".equals(noteTypeFilter)) {
                String noteType = String.valueOf(metadata.getOrDefault("type", ""));
                if (!noteTypeFilter.equals(noteType)) {
                    continue;
                }
            }

            try {
                // 读取笔记内容
                String filePath = String.valueOf(metadata.get("file_path"));
                String rawContent = Files.readString(Path.of(filePath), StandardCharsets.UTF_8);
                NoteParts parts = parseMarkdown(rawContent);

                String title = String.valueOf(metadata.getOrDefault("title", ""));
                String content = parts.content;

                // 在标题和内容中搜索
                if (title.toLowerCase().contains(queryLower)
                        || content.toLowerCase().contains(queryLower)) {
                    Map<String, Object> note = new LinkedHashMap<>();
                    note.put("note_id", noteId);
                    note.put("title", title);
                    note.put("type", metadata.get("type"));
                    note.put("tags", metadata.get("tags"));
                    note.put("content", content);
                    note.put("updated_at", metadata.get("updated_at"));
                    results.add(note);
                }
            } catch (IOException e) {
                log.warn("[NoteTool] 读取笔记 {} 失败: {}", noteId, e.getMessage());
            }
        }

        // 按更新时间降序排序
        results.sort((a, b) -> {
            String ta = String.valueOf(a.getOrDefault("updated_at", ""));
            String tb = String.valueOf(b.getOrDefault("updated_at", ""));
            return tb.compareTo(ta);
        });

        // 截取上限
        if (results.size() > limit) {
            results = results.subList(0, limit);
        }

        StringBuilder sb = new StringBuilder();
        sb.append("🔍 搜索结果 (").append(results.size()).append(" 条):\n\n");
        for (Map<String, Object> note : results) {
            sb.append("- **").append(note.get("title")).append("**")
                    .append(" [").append(note.get("type")).append("]")
                    .append("\n  ").append(note.get("content")).append("\n\n");
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("results", results);
        data.put("total", results.size());

        return ToolResponse.success(sb.toString(), data);
    }

    // ==================== 操作 5: list ====================

    /**
     * 列出笔记。
     * <p>
     * 参数:
     * <ul>
     *   <li>note_type — 按类型过滤（可选）</li>
     *   <li>limit — 返回数量上限（默认 20）</li>
     * </ul>
     */
    private ToolResponse handleList(Map<String, Object> params) {
        String noteTypeFilter = String.valueOf(params.getOrDefault("note_type", ""));
        int limit = params.containsKey("limit")
                ? Integer.parseInt(String.valueOf(params.get("limit")))
                : 20;

        List<Map<String, Object>> results = new ArrayList<>();

        for (Map.Entry<String, Map<String, Object>> entry : index.entrySet()) {
            Map<String, Object> metadata = entry.getValue();

            // 类型过滤
            if (!noteTypeFilter.isBlank() && !"null".equals(noteTypeFilter)) {
                String noteType = String.valueOf(metadata.getOrDefault("type", ""));
                if (!noteTypeFilter.equals(noteType)) {
                    continue;
                }
            }

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("note_id", entry.getKey());
            item.put("title", metadata.get("title"));
            item.put("type", metadata.get("type"));
            item.put("tags", metadata.get("tags"));
            item.put("created_at", metadata.get("created_at"));
            item.put("updated_at", metadata.get("updated_at"));
            results.add(item);
        }

        // 按更新时间降序排序
        results.sort((a, b) -> {
            String ta = String.valueOf(a.getOrDefault("updated_at", ""));
            String tb = String.valueOf(b.getOrDefault("updated_at", ""));
            return tb.compareTo(ta);
        });

        if (results.size() > limit) {
            results = results.subList(0, limit);
        }

        StringBuilder sb = new StringBuilder();
        sb.append("📋 笔记列表 (").append(results.size()).append(" 条):\n\n");
        for (Map<String, Object> item : results) {
            sb.append("- **").append(item.get("title")).append("**")
                    .append(" [").append(item.get("type")).append("]")
                    .append(" (ID: ").append(item.get("note_id")).append(")")
                    .append("\n");
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("notes", results);
        data.put("total", results.size());

        return ToolResponse.success(sb.toString(), data);
    }

    // ==================== 操作 6: summary ====================

    /**
     * 笔记摘要统计。
     */
    private ToolResponse handleSummary() {
        int totalCount = index.size();

        // 按类型统计
        Map<String, Integer> typeCounts = new LinkedHashMap<>();
        for (Map<String, Object> metadata : index.values()) {
            String noteType = String.valueOf(metadata.getOrDefault("type", TYPE_GENERAL));
            typeCounts.merge(noteType, 1, Integer::sum);
        }

        // 最近的笔记
        List<Map<String, Object>> recentNotes = new ArrayList<>(index.values());
        recentNotes.sort((a, b) -> {
            String ta = String.valueOf(a.getOrDefault("updated_at", ""));
            String tb = String.valueOf(b.getOrDefault("updated_at", ""));
            return tb.compareTo(ta);
        });
        if (recentNotes.size() > 5) {
            recentNotes = recentNotes.subList(0, 5);
        }

        StringBuilder sb = new StringBuilder();
        sb.append("📊 笔记摘要\n\n");
        sb.append("总笔记数: ").append(totalCount).append("\n\n");
        sb.append("类型分布:\n");
        for (Map.Entry<String, Integer> entry : typeCounts.entrySet()) {
            sb.append("- ").append(entry.getKey()).append(": ").append(entry.getValue()).append("\n");
        }
        sb.append("\n最近更新:\n");
        for (Map<String, Object> note : recentNotes) {
            sb.append("- ").append(note.get("title"))
                    .append(" [").append(note.get("type")).append("]")
                    .append(" (").append(note.get("updated_at")).append(")\n");
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("total_notes", totalCount);
        data.put("type_distribution", typeCounts);
        data.put("recent_notes", recentNotes.stream().map(n -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", n.get("id"));
            item.put("title", n.get("title"));
            item.put("type", n.get("type"));
            item.put("updated_at", n.get("updated_at"));
            return item;
        }).collect(Collectors.toList()));

        return ToolResponse.success(sb.toString(), data);
    }

    // ==================== 操作 7: delete ====================

    /**
     * 删除笔记。
     * <p>
     * 参数:
     * <ul>
     *   <li>note_id — 笔记 ID（必填）</li>
     * </ul>
     */
    private ToolResponse handleDelete(Map<String, Object> params) {
        String noteId = String.valueOf(params.getOrDefault("note_id", ""));

        if (noteId.isBlank()) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "缺少必要参数: note_id");
        }

        if (!index.containsKey(noteId)) {
            return ToolResponse.error(ToolErrorCode.NOT_FOUND, "笔记不存在: " + noteId);
        }

        try {
            // 1. 删除文件
            Map<String, Object> metadata = index.get(noteId);
            String filePath = String.valueOf(metadata.get("file_path"));
            Path file = Path.of(filePath);
            if (Files.exists(file)) {
                Files.delete(file);
            }

            // 2. 从索引中移除
            String title = String.valueOf(metadata.getOrDefault("title", noteId));
            index.remove(noteId);
            saveIndex();

            String result = String.format("✅ 笔记已删除: %s", title);

            return ToolResponse.success(result);

        } catch (IOException e) {
            return ToolResponse.error(ToolErrorCode.EXECUTION_ERROR,
                    "❌ 删除笔记失败: " + e.getMessage());
        }
    }

    // ==================== Markdown 文件操作 ====================

    /**
     * 构建 Markdown 文件内容（YAML 前置元数据 + 正文）。
     */
    private String buildMarkdown(Map<String, Object> metadata, String content) {
        StringBuilder sb = new StringBuilder();

        // YAML 前置元数据
        sb.append("---\n");
        for (Map.Entry<String, Object> entry : metadata.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();

            if ("tags".equals(key) && value instanceof List) {
                @SuppressWarnings("unchecked")
                List<String> tags = (List<String>) value;
                if (tags.isEmpty()) {
                    sb.append("tags: []\n");
                } else {
                    sb.append("tags: [")
                            .append(String.join(", ", tags))
                            .append("]\n");
                }
            } else if (value instanceof String) {
                sb.append(key).append(": ").append(value).append("\n");
            } else {
                sb.append(key).append(": ").append(value).append("\n");
            }
        }
        sb.append("---\n\n");

        // Markdown 正文
        sb.append(content);

        return sb.toString();
    }

    /**
     * 解析 Markdown 文件，分离 YAML 前置元数据和正文。
     */
    private NoteParts parseMarkdown(String rawContent) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        String content = rawContent.trim();

        if (content.startsWith("---")) {
            int secondDelimiter = content.indexOf("---", 3);
            if (secondDelimiter > 0) {
                String yamlStr = content.substring(3, secondDelimiter).trim();
                content = content.substring(secondDelimiter + 3).trim();

                // 解析 YAML 键值对
                for (String line : yamlStr.split("\n")) {
                    line = line.trim();
                    if (line.isEmpty()) continue;

                    int colonIdx = line.indexOf(':');
                    if (colonIdx > 0) {
                        String key = line.substring(0, colonIdx).trim();
                        String value = line.substring(colonIdx + 1).trim();

                        // 处理 tags: [tag1, tag2] 格式
                        if (value.startsWith("[") && value.endsWith("]")) {
                            String inner = value.substring(1, value.length() - 1);
                            List<String> tags = inner.isEmpty()
                                    ? List.of()
                                    : Arrays.stream(inner.split(","))
                                            .map(String::trim)
                                            .filter(t -> !t.isEmpty())
                                            .collect(Collectors.toList());
                            metadata.put(key, tags);
                        } else {
                            // 去掉可能的值引号
                            if (value.startsWith("\"") && value.endsWith("\"")) {
                                value = value.substring(1, value.length() - 1);
                            } else if (value.startsWith("'") && value.endsWith("'")) {
                                value = value.substring(1, value.length() - 1);
                            }
                            metadata.put(key, value);
                        }
                    }
                }
            }
        }

        return new NoteParts(metadata, content);
    }

    /**
     * 格式化元数据为可读字符串。
     */
    private String formatMetadata(Map<String, Object> metadata) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Object> entry : metadata.entrySet()) {
            sb.append(entry.getKey()).append(": ").append(entry.getValue()).append("\n");
        }
        return sb.toString();
    }

    // ==================== 索引管理 ====================

    /**
     * 从文件加载索引。
     */
    @SuppressWarnings("unchecked")
    private void loadIndex() {
        if (Files.exists(indexPath)) {
            try {
                String json = Files.readString(indexPath, StandardCharsets.UTF_8);
                Map<String, Object> raw = OBJECT_MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {});
                for (Map.Entry<String, Object> entry : raw.entrySet()) {
                    if (entry.getValue() instanceof Map) {
                        index.put(entry.getKey(), (Map<String, Object>) entry.getValue());
                    }
                }
                log.info("[NoteTool] 已加载 {} 条笔记索引", index.size());
            } catch (IOException e) {
                log.warn("[NoteTool] 加载索引失败，使用空索引: {}", e.getMessage());
            }
        }
    }

    /**
     * 保存索引到文件。
     */
    private void saveIndex() throws IOException {
        // 确保目录存在
        Files.createDirectories(workspacePath);

        String json = OBJECT_MAPPER.writerWithDefaultPrettyPrinter()
                .writeValueAsString(index);
        Files.writeString(indexPath, json, StandardCharsets.UTF_8);
    }

    // ==================== 内部类 ====================

    /**
     * Markdown 解析结果。
     */
    private static class NoteParts {
        final Map<String, Object> metadata;
        String content;

        NoteParts(Map<String, Object> metadata, String content) {
            this.metadata = metadata;
            this.content = content;
        }
    }

    // ==================== Getter ====================

    public Path getWorkspacePath() {
        return workspacePath;
    }

    public Map<String, Map<String, Object>> getIndex() {
        return Collections.unmodifiableMap(index);
    }
}
