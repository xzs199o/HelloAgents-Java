package com.helloagents.tools.builtin;

import com.helloagents.memory.MemoryItem;
import com.helloagents.memory.MemoryManager;
import com.helloagents.memory.MemoryType;
import com.helloagents.memory.config.MemoryConfig;
import com.helloagents.tools.Tool;
import com.helloagents.tools.ToolErrorCode;
import com.helloagents.tools.ToolParameter;
import com.helloagents.tools.ToolResponse;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 记忆工具 — 智能体的统一记忆管理接口。
 * <p>
 * 对应 Python: {@code hello_agents/tools/builtin/memory_tool.py MemoryTool}
 * <p>
 * 支持的操作：
 * <ul>
 *   <li><b>add</b> — 添加记忆（4 种类型：working / episodic / semantic / perceptual）</li>
 *   <li><b>search</b> — 搜索记忆</li>
 *   <li><b>summary</b> — 获取记忆摘要</li>
 *   <li><b>stats</b> — 获取统计信息</li>
 *   <li><b>update</b> — 更新记忆</li>
 *   <li><b>remove</b> — 删除记忆</li>
 *   <li><b>forget</b> — 遗忘记忆（多种策略）</li>
 *   <li><b>consolidate</b> — 整合记忆（短期 → 长期）</li>
 *   <li><b>clear_all</b> — 清空所有记忆</li>
 * </ul>
 * <p>
 * 设计模式：统一入口（execute），按 action 分发到具体操作方法。
 */
public class MemoryTool extends Tool {

    private final MemoryManager memoryManager;

    /** 当前会话 ID */
    private String currentSessionId;

    /** 会话 ID 生成格式 */
    private static final DateTimeFormatter SESSION_FORMATTER =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    /**
     * 使用默认配置创建记忆工具（启用 working/episodic/semantic）。
     */
    public MemoryTool() {
        this(new MemoryConfig(), "default_user",
                List.of("working", "episodic", "semantic"));
    }

    /**
     * 使用 MemoryManager 实例。
     */
    public MemoryTool(MemoryManager memoryManager) {
        super("memory",
                "记忆管理工具 — 支持添加、搜索、更新、删除、遗忘、整合记忆等操作。"
                        + "记忆类型: working(工作记忆), episodic(情景记忆), semantic(语义记忆), perceptual(感知记忆)。"
                        + "支持多种遗忘策略: importance_based, time_based, capacity_based。",
                false);
        this.memoryManager = memoryManager;
    }

    /**
     * 完整构造函数 — 自动创建 MemoryManager。
     *
     * @param config      记忆配置
     * @param userId      用户 ID
     * @param memoryTypes 启用的记忆类型列表
     */
    public MemoryTool(MemoryConfig config, String userId, List<String> memoryTypes) {
        super("memory",
                "记忆管理工具 — 支持添加、搜索、更新、删除、遗忘、整合记忆等操作。"
                        + "记忆类型: working(工作记忆), episodic(情景记忆), semantic(语义记忆), perceptual(感知记忆)。"
                        + "支持多种遗忘策略: importance_based, time_based, capacity_based。",
                false);

        Set<String> types = new HashSet<>(memoryTypes);
        this.memoryManager = new MemoryManager(
                config,
                userId,
                types.contains("working"),
                types.contains("episodic"),
                types.contains("semantic"),
                types.contains("perceptual")
        );
    }

    @Override
    public List<ToolParameter> getParameters() {
        return List.of(
                new ToolParameter("action", "string", "要执行的操作: add, search, summary, stats, update, remove, forget, consolidate, clear_all", true),
                new ToolParameter("content", "string", "记忆内容（add/update 操作需要）", false),
                new ToolParameter("memory_type", "string", "记忆类型: working, episodic, semantic, perceptual（默认 working）", false),
                new ToolParameter("importance", "number", "重要性 0.0~1.0（默认 0.5）", false),
                new ToolParameter("query", "string", "搜索查询（search 操作需要）", false),
                new ToolParameter("limit", "integer", "返回数量上限（默认 5）", false),
                new ToolParameter("memory_id", "string", "记忆 ID（update/remove 操作需要）", false),
                new ToolParameter("strategy", "string", "遗忘策略: importance_based, time_based, capacity_based", false),
                new ToolParameter("from_type", "string", "源记忆类型（consolidate 操作，默认 working）", false),
                new ToolParameter("to_type", "string", "目标记忆类型（consolidate 操作，默认 episodic）", false),
                new ToolParameter("importance_threshold", "number", "重要性阈值（consolidate/forget 操作，默认 0.7）", false)
        );
    }

    @Override
    public ToolResponse run(Map<String, Object> parameters) {
        // 从参数中提取 action
        String action = parameters.containsKey("action")
                ? String.valueOf(parameters.get("action"))
                : "";

        if (action.isBlank()) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM,
                    "缺少必要参数: action，支持: add, search, summary, stats, update, remove, forget, consolidate, clear_all");
        }

        try {
            return switch (action) {
                case "add" -> handleAdd(parameters);
                case "search" -> handleSearch(parameters);
                case "summary" -> handleSummary();
                case "stats" -> handleStats();
                case "update" -> handleUpdate(parameters);
                case "remove" -> handleRemove(parameters);
                case "forget" -> handleForget(parameters);
                case "consolidate" -> handleConsolidate(parameters);
                case "clear_all" -> handleClearAll();
                default -> ToolResponse.error(ToolErrorCode.INVALID_PARAM,
                        "不支持的操作: " + action + "，支持: add, search, summary, stats, update, remove, forget, consolidate, clear_all");
            };
        } catch (Exception e) {
            return ToolResponse.error(ToolErrorCode.EXECUTION_ERROR,
                    "❌ 执行记忆操作失败: " + e.getMessage());
        }
    }

    // ==================== 操作 1: add ====================

    /**
     * 添加记忆。
     * <p>
     * 参数：
     * <ul>
     *   <li>content — 记忆内容（必填）</li>
     *   <li>memory_type — 记忆类型（默认 working）</li>
     *   <li>importance — 重要性 0.0~1.0（默认 0.5）</li>
     *   <li>file_path — 感知记忆的文件路径（可选）</li>
     *   <li>modality — 感知记忆的模态（可选，自动推断）</li>
     * </ul>
     */
    private ToolResponse handleAdd(Map<String, Object> params) {
        String content = params.containsKey("content")
                ? String.valueOf(params.get("content"))
                : "";
        if (content.isBlank()) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "添加记忆失败: content 不能为空");
        }

        // 解析记忆类型
        String memoryTypeStr = params.containsKey("memory_type")
                ? String.valueOf(params.get("memory_type"))
                : "working";
        MemoryType memoryType;
        try {
            memoryType = MemoryType.fromCode(memoryTypeStr);
        } catch (IllegalArgumentException e) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "添加记忆失败: " + e.getMessage());
        }

        // 解析重要性
        double importance = 0.5;
        if (params.containsKey("importance")) {
            Object impObj = params.get("importance");
            if (impObj instanceof Number) {
                importance = ((Number) impObj).doubleValue();
            } else {
                try {
                    importance = Double.parseDouble(String.valueOf(impObj));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        importance = Math.max(0.0, Math.min(1.0, importance));

        // 确保会话 ID 存在
        ensureSessionId();

        // 构建元数据
        Map<String, Object> metadata = new LinkedHashMap<>();

        // 感知记忆的文件处理
        if (memoryType == MemoryType.PERCEPTUAL) {
            String filePath = params.containsKey("file_path")
                    ? String.valueOf(params.get("file_path"))
                    : null;
            if (filePath != null && !filePath.isBlank()) {
                metadata.put("raw_data", filePath);
                String modality = params.containsKey("modality")
                        ? String.valueOf(params.get("modality"))
                        : inferModality(filePath);
                metadata.put("modality", modality);
            }
        }

        // 添加会话和时间信息
        metadata.put("session_id", currentSessionId);
        metadata.put("timestamp", LocalDateTime.now().toString());

        // 添加额外的自定义元数据
        for (Map.Entry<String, Object> entry : params.entrySet()) {
            String key = entry.getKey();
            if (!key.equals("action") && !key.equals("content")
                    && !key.equals("memory_type") && !key.equals("importance")
                    && !key.equals("file_path") && !key.equals("modality")) {
                metadata.put(key, entry.getValue());
            }
        }

        // 存储记忆
        String memoryId = memoryManager.addMemory(content, memoryType, importance, metadata);

        return ToolResponse.success("✅ 记忆已添加 (ID: " + memoryId.substring(0, Math.min(8, memoryId.length())) + "...)");
    }

    // ==================== 操作 2: search ====================

    /**
     * 搜索记忆。
     * <p>
     * 参数：
     * <ul>
     *   <li>query — 搜索查询（必填）</li>
     *   <li>limit — 返回数量上限（默认 5）</li>
     *   <li>memory_type — 单一记忆类型过滤（可选）</li>
     *   <li>memory_types — 多记忆类型过滤（可选，list）</li>
     *   <li>min_importance — 最低重要性（默认 0.1）</li>
     * </ul>
     */
    @SuppressWarnings("unchecked")
    private ToolResponse handleSearch(Map<String, Object> params) {
        String query = params.containsKey("query")
                ? String.valueOf(params.get("query"))
                : "";
        if (query.isBlank()) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "搜索记忆失败: query 不能为空");
        }

        int limit = 5;
        if (params.containsKey("limit")) {
            Object limitObj = params.get("limit");
            if (limitObj instanceof Number) {
                limit = ((Number) limitObj).intValue();
            }
        }

        double minImportance = 0.1;
        if (params.containsKey("min_importance")) {
            Object impObj = params.get("min_importance");
            if (impObj instanceof Number) {
                minImportance = ((Number) impObj).doubleValue();
            }
        }

        // 解析记忆类型过滤
        List<MemoryType> memoryTypes = null;
        if (params.containsKey("memory_types") && params.get("memory_types") instanceof List) {
            List<String> typeStrs = (List<String>) params.get("memory_types");
            memoryTypes = typeStrs.stream()
                    .map(s -> {
                        try {
                            return MemoryType.fromCode(s);
                        } catch (IllegalArgumentException e) {
                            return null;
                        }
                    })
                    .filter(Objects::nonNull)
                    .collect(Collectors.toList());
        } else if (params.containsKey("memory_type")) {
            try {
                memoryTypes = List.of(MemoryType.fromCode(String.valueOf(params.get("memory_type"))));
            } catch (IllegalArgumentException ignored) {
            }
        }

        // 执行检索
        var results = memoryManager.retrieveMemories(query, limit, memoryTypes, minImportance);

        if (results.isEmpty()) {
            return ToolResponse.success("🔍 未找到与 '" + query + "' 相关的记忆");
        }

        // 格式化结果
        StringBuilder sb = new StringBuilder();
        sb.append("🔍 找到 ").append(results.size()).append(" 条相关记忆:\n");

        for (int i = 0; i < results.size(); i++) {
            MemoryItem item = results.get(i);
            String typeLabel = item.getMemoryType().getLabel();
            String preview = item.getPreview(80);

            sb.append(i + 1).append(". [").append(typeLabel).append("] ")
                    .append(preview)
                    .append(" (重要性: ").append(String.format("%.2f", item.getImportance()))
                    .append(")\n");
        }

        return ToolResponse.success(sb.toString().trim());
    }

    // ==================== 操作 3: summary ====================

    /**
     * 获取记忆系统摘要。
     */
    private ToolResponse handleSummary() {
        String summary = memoryManager.getSummary();
        return ToolResponse.success(summary);
    }

    // ==================== 操作 4: stats ====================

    /**
     * 获取记忆统计信息。
     */
    private ToolResponse handleStats() {
        Map<String, Object> stats = memoryManager.getStats();

        StringBuilder sb = new StringBuilder();
        sb.append("📊 记忆统计信息\n");
        sb.append("=" .repeat(30)).append("\n");
        sb.append("总计: ").append(stats.get("total_count")).append(" 条\n");
        sb.append("每类型上限: ").append(stats.get("max_per_type")).append(" 条\n");
        sb.append("平均重要性: ").append(stats.get("avg_importance")).append("\n\n");

        for (MemoryType type : MemoryType.values()) {
            Object count = stats.get(type.getCode() + "_count");
            sb.append("  ").append(type.getLabel()).append(": ").append(count).append(" 条\n");
        }

        return ToolResponse.success(sb.toString().trim());
    }

    // ==================== 操作 5: update ====================

    /**
     * 更新记忆内容。
     * <p>
     * 参数：
     * <ul>
     *   <li>memory_id — 要更新的记忆 ID（必填）</li>
     *   <li>content — 新内容（必填）</li>
     * </ul>
     */
    private ToolResponse handleUpdate(Map<String, Object> params) {
        String memoryId = params.containsKey("memory_id")
                ? String.valueOf(params.get("memory_id"))
                : "";
        String content = params.containsKey("content")
                ? String.valueOf(params.get("content"))
                : "";

        if (memoryId.isBlank()) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "更新记忆失败: memory_id 不能为空");
        }
        if (content.isBlank()) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "更新记忆失败: content 不能为空");
        }

        boolean success = memoryManager.updateMemory(memoryId, content);
        if (success) {
            return ToolResponse.success("✅ 记忆已更新 (ID: " + memoryId.substring(0, Math.min(8, memoryId.length())) + "...)");
        } else {
            return ToolResponse.error(ToolErrorCode.NOT_FOUND, "更新记忆失败: 未找到 memory_id=" + memoryId);
        }
    }

    // ==================== 操作 6: remove ====================

    /**
     * 删除指定记忆。
     * <p>
     * 参数：
     * <ul>
     *   <li>memory_id — 要删除的记忆 ID（必填）</li>
     * </ul>
     */
    private ToolResponse handleRemove(Map<String, Object> params) {
        String memoryId = params.containsKey("memory_id")
                ? String.valueOf(params.get("memory_id"))
                : "";

        if (memoryId.isBlank()) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "删除记忆失败: memory_id 不能为空");
        }

        boolean success = memoryManager.removeMemory(memoryId);
        if (success) {
            return ToolResponse.success("🗑️ 记忆已删除 (ID: " + memoryId.substring(0, Math.min(8, memoryId.length())) + "...)");
        } else {
            return ToolResponse.error(ToolErrorCode.NOT_FOUND, "删除记忆失败: 未找到 memory_id=" + memoryId);
        }
    }

    // ==================== 操作 7: forget ====================

    /**
     * 遗忘记忆（支持多种策略）。
     * <p>
     * 参数：
     * <ul>
     *   <li>strategy — 遗忘策略（默认 importance_based）</li>
     *   <li>threshold — 阈值（默认 0.1）</li>
     *   <li>max_age_days — 最大保留天数（默认 30，仅 time_based 策略）</li>
     * </ul>
     */
    private ToolResponse handleForget(Map<String, Object> params) {
        String strategyStr = params.containsKey("strategy")
                ? String.valueOf(params.get("strategy"))
                : "importance_based";

        MemoryManager.ForgetStrategy strategy;
        try {
            strategy = MemoryManager.ForgetStrategy.fromCode(strategyStr);
        } catch (IllegalArgumentException e) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "遗忘记忆失败: " + e.getMessage());
        }

        double threshold = 0.1;
        if (params.containsKey("threshold")) {
            Object thrObj = params.get("threshold");
            if (thrObj instanceof Number) {
                threshold = ((Number) thrObj).doubleValue();
            }
        }

        int maxAgeDays = 30;
        if (params.containsKey("max_age_days")) {
            Object daysObj = params.get("max_age_days");
            if (daysObj instanceof Number) {
                maxAgeDays = ((Number) daysObj).intValue();
            }
        }

        int count = memoryManager.forgetMemories(strategy, threshold, maxAgeDays);

        return ToolResponse.success("🧹 已遗忘 " + count + " 条记忆（策略: " + strategy.getCode() + "）");
    }

    // ==================== 操作 8: consolidate ====================

    /**
     * 整合记忆 — 将重要的短期记忆提升为长期记忆。
     * <p>
     * 参数：
     * <ul>
     *   <li>from_type — 源记忆类型（默认 working）</li>
     *   <li>to_type — 目标记忆类型（默认 episodic）</li>
     *   <li>importance_threshold — 重要性阈值（默认 0.7）</li>
     * </ul>
     */
    private ToolResponse handleConsolidate(Map<String, Object> params) {
        String fromTypeStr = params.containsKey("from_type")
                ? String.valueOf(params.get("from_type"))
                : "working";
        String toTypeStr = params.containsKey("to_type")
                ? String.valueOf(params.get("to_type"))
                : "episodic";

        MemoryType fromType, toType;
        try {
            fromType = MemoryType.fromCode(fromTypeStr);
            toType = MemoryType.fromCode(toTypeStr);
        } catch (IllegalArgumentException e) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "整合记忆失败: " + e.getMessage());
        }

        double importanceThreshold = 0.7;
        if (params.containsKey("importance_threshold")) {
            Object thrObj = params.get("importance_threshold");
            if (thrObj instanceof Number) {
                importanceThreshold = ((Number) thrObj).doubleValue();
            }
        }

        int count = memoryManager.consolidateMemories(fromType, toType, importanceThreshold);

        return ToolResponse.success("🔄 已整合 " + count + " 条记忆为长期记忆（"
                + fromType.getCode() + " → " + toType.getCode()
                + "，阈值=" + importanceThreshold + "）");
    }

    // ==================== 操作 9: clear_all ====================

    /**
     * 清空所有记忆。
     */
    private ToolResponse handleClearAll() {
        int count = memoryManager.clearAll();
        return ToolResponse.success("🗑️ 已清空所有记忆，共 " + count + " 条");
    }

    // ==================== 内部辅助方法 ====================

    /**
     * 确保当前会话 ID 存在。
     */
    private void ensureSessionId() {
        if (currentSessionId == null) {
            currentSessionId = "session_" + LocalDateTime.now().format(SESSION_FORMATTER);
        }
    }

    /**
     * 根据文件路径推断模态类型。
     */
    private String inferModality(String filePath) {
        if (filePath == null) return "unknown";
        String lower = filePath.toLowerCase();

        if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".gif") || lower.endsWith(".bmp") || lower.endsWith(".webp")) {
            return "image";
        } else if (lower.endsWith(".mp3") || lower.endsWith(".wav") || lower.endsWith(".flac")
                || lower.endsWith(".aac") || lower.endsWith(".ogg")) {
            return "audio";
        } else if (lower.endsWith(".mp4") || lower.endsWith(".avi") || lower.endsWith(".mov")
                || lower.endsWith(".mkv") || lower.endsWith(".webm")) {
            return "video";
        } else if (lower.endsWith(".txt") || lower.endsWith(".md") || lower.endsWith(".pdf")
                || lower.endsWith(".doc") || lower.endsWith(".docx")) {
            return "text";
        } else if (lower.endsWith(".py") || lower.endsWith(".java") || lower.endsWith(".js")
                || lower.endsWith(".ts") || lower.endsWith(".html") || lower.endsWith(".css")) {
            return "code";
        }

        return "unknown";
    }
}
