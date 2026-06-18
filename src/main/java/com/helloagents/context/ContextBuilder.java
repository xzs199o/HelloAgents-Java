package com.helloagents.context;

import com.helloagents.core.message.Message;
import com.helloagents.tools.ToolResponse;
import com.helloagents.tools.builtin.MemoryTool;
import com.helloagents.tools.builtin.NoteTool;
import com.helloagents.tools.builtin.rag.RAGTool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * ContextBuilder — GSSC (Gather-Select-Structure-Compress) 上下文构建流水线。
 * <p>
 * 对应 Python: {@code hello_agents/context/context_builder.py ContextBuilder}
 * <p>
 * 设计理念是"简单高效"，去除不必要的复杂性，统一以"相关性+新近性"的分数进行选择，
 * 符合 Agent 模块化与可维护性的工程取向。
 * <p>
 * 核心流水线：
 * <ol>
 *   <li><b>Gather</b> — 从多个来源汇集候选信息（系统指令、记忆、RAG、对话历史、自定义）</li>
 *   <li><b>Select</b> — 基于相关性和新近性评分，在 token 预算内选择最优信息</li>
 *   <li><b>Structure</b> — 将选中的信息组织成结构化的上下文模板</li>
 *   <li><b>Compress</b> — 对超限上下文进行兜底压缩</li>
 * </ol>
 */
public class ContextBuilder {

    private static final Logger log = LoggerFactory.getLogger(ContextBuilder.class);

    /** Token 计数器 */
    private TokenCounter tokenCounter;

    /** 记忆工具（可选） */
    private MemoryTool memoryTool;

    /** RAG 工具（可选） */
    private RAGTool ragTool;

    /** 笔记工具（可选） */
    private NoteTool noteTool;

    /** 上下文构建配置 */
    private ContextConfig config;

    // ==================== 构造方法 ====================

    public ContextBuilder() {
        this(null, null, null, ContextConfig.createDefault());
    }

    public ContextBuilder(ContextConfig config) {
        this(null, null, null, config);
    }

    public ContextBuilder(MemoryTool memoryTool, RAGTool ragTool) {
        this(memoryTool, ragTool, null, ContextConfig.createDefault());
    }

    public ContextBuilder(MemoryTool memoryTool, RAGTool ragTool, ContextConfig config) {
        this(memoryTool, ragTool, null, config);
    }

    public ContextBuilder(MemoryTool memoryTool, RAGTool ragTool, NoteTool noteTool, ContextConfig config) {
        this.tokenCounter = new TokenCounter();
        this.memoryTool = memoryTool;
        this.ragTool = ragTool;
        this.noteTool = noteTool;
        this.config = config != null ? config : ContextConfig.createDefault();
    }

    // ==================== 公共入口 ====================

    /**
     * 构建优化的上下文。
     * <p>
     * 对应 Python: {@code ContextBuilder.build()}
     * <p>
     * 执行完整的 GSSC 流水线：汇集 → 选择 → 结构化 → 压缩。
     *
     * @param userQuery            用户查询
     * @param conversationHistory  对话历史（可选）
     * @param systemInstructions   系统指令（可选）
     * @param customPackets        自定义信息包（可选）
     * @return 结构化的上下文字符串
     */
    public String build(String userQuery,
                         List<Message> conversationHistory,
                         String systemInstructions,
                         List<ContextPacket> customPackets) {

        if (userQuery == null || userQuery.isBlank()) {
            throw new IllegalArgumentException("userQuery must not be empty");
        }

        // 步骤 1: Gather — 汇集所有候选信息
        List<ContextPacket> allPackets = gather(userQuery, conversationHistory, systemInstructions, customPackets);
        log.info("[ContextBuilder] 汇集了 {} 个候选信息包", allPackets.size());

        // 步骤 2: Select — 选择最优信息
        List<ContextPacket> selected = select(allPackets, userQuery);
        log.info("[ContextBuilder] 选择了 {} 个信息包", selected.size());

        // 步骤 3: Structure — 结构化输出
        String context = structure(selected, userQuery);
        log.info("[ContextBuilder] 结构化完成，长度={} 字符", context.length());

        // 步骤 4: Compress — 兜底压缩
        if (config.isEnableCompression()) {
            String compressed = compress(context);
            if (!compressed.equals(context)) {
                log.info("[ContextBuilder] 压缩完成: {} -> {} 字符", context.length(), compressed.length());
            }
            return compressed;
        }

        return context;
    }

    /**
     * 简化版 build — 仅需用户查询。
     */
    public String build(String userQuery) {
        return build(userQuery, null, null, null);
    }

    // ==================== 步骤 1: Gather ====================

    /**
     * 汇集所有候选信息。
     * <p>
     * 对应 Python: {@code ContextBuilder._gather()}
     */
    protected List<ContextPacket> gather(String userQuery,
                                          List<Message> conversationHistory,
                                          String systemInstructions,
                                          List<ContextPacket> customPackets) {
        List<ContextPacket> packets = new ArrayList<>();

        // 1. 系统指令（最高优先级，不参与评分）
        if (systemInstructions != null && !systemInstructions.isBlank()) {
            packets.add(ContextPacket.builder()
                    .content(systemInstructions)
                    .timestamp(LocalDateTime.now())
                    .tokenCount(countTokens(systemInstructions))
                    .relevanceScore(1.0)
                    .putMetadata("type", "system_instruction")
                    .putMetadata("priority", "high")
                    .build());
        }

        // 2. 从记忆系统检索相关记忆
        if (memoryTool != null) {
            try {
                ToolResponse memResponse = memoryTool.run(Map.of(
                        "action", "search",
                        "query", userQuery,
                        "limit", 10,
                        "min_importance", 0.3
                ));
                packets.addAll(parseMemoryResults(memResponse));
            } catch (Exception e) {
                log.warn("[ContextBuilder] 记忆检索失败: {}", e.getMessage());
            }
        }

        // 3. 从 RAG 系统检索相关知识
        if (ragTool != null) {
            try {
                ToolResponse ragResponse = ragTool.run(Map.of(
                        "action", "search",
                        "query", userQuery,
                        "top_k", 5,
                        "enable_mqe", false,
                        "enable_hyde", false
                ));
                packets.addAll(parseRagResults(ragResponse));
            } catch (Exception e) {
                log.warn("[ContextBuilder] RAG 检索失败: {}", e.getMessage());
            }
        }

        // 4. 添加对话历史（仅保留最近的 N 条）
        if (conversationHistory != null && !conversationHistory.isEmpty()) {
            int recentCount = Math.min(5, conversationHistory.size());
            List<Message> recentHistory = conversationHistory.subList(
                    conversationHistory.size() - recentCount, conversationHistory.size());
            for (Message msg : recentHistory) {
                packets.add(ContextPacket.builder()
                        .content(msg.getRole() + ": " + msg.getContent())
                        .timestamp(msg.getTimestamp() != null ? msg.getTimestamp() : LocalDateTime.now())
                        .tokenCount(countTokens(msg.getContent()))
                        .relevanceScore(0.6)
                        .putMetadata("type", "conversation_history")
                        .putMetadata("role", msg.getRole())
                        .build());
            }
        }

        // 5. 从 NoteTool 检索相关笔记
        if (noteTool != null) {
            try {
                ToolResponse noteResponse = noteTool.run(Map.of(
                        "action", "search",
                        "query", userQuery,
                        "limit", 5
                ));
                packets.addAll(parseNoteResults(noteResponse));
            } catch (Exception e) {
                log.warn("[ContextBuilder] 笔记检索失败: {}", e.getMessage());
            }
        }

        // 6. 添加自定义信息包
        if (customPackets != null) {
            packets.addAll(customPackets);
        }

        return packets;
    }

    // ==================== 步骤 2: Select ====================

    /**
     * 选择最相关的信息包。
     * <p>
     * 对应 Python: {@code ContextBuilder._select()}
     */
    protected List<ContextPacket> select(List<ContextPacket> packets, String userQuery) {
        // 1. 分离高优先级包（系统指令等）和其他信息
        List<ContextPacket> highPriority = new ArrayList<>();
        List<ContextPacket> others = new ArrayList<>();
        for (ContextPacket packet : packets) {
            if (packet.isHighPriority()) {
                highPriority.add(packet);
            } else {
                others.add(packet);
            }
        }

        // 2. 计算高优先级包占用的 token
        int highPriorityTokens = highPriority.stream().mapToInt(ContextPacket::getTokenCount).sum();
        int availableTokens = config.getAvailableTokens() - highPriorityTokens;

        if (availableTokens <= 0) {
            log.warn("[ContextBuilder] 高优先级信息已占满所有 token 预算");
            return highPriority;
        }

        // 3. 为其他信息计算综合分数
        List<ScoredPacket> scored = new ArrayList<>();
        for (ContextPacket packet : others) {
            // 计算相关性分数
            double relevance = packet.getRelevanceScore();
            if (relevance <= 0.5) { // 默认值或未计算
                relevance = calculateRelevance(packet.getContent(), userQuery);
            }

            // 计算新近性分数
            double recency = calculateRecency(packet.getTimestamp());

            // 综合分数 = 相关性权重 × 相关性 + 新近性权重 × 新近性
            double combinedScore = config.getRelevanceWeight() * relevance
                    + config.getRecencyWeight() * recency;

            // 更新回 packet
            packet.setRelevanceScore(relevance);

            // 过滤低于最低相关性阈值的信息
            if (relevance >= config.getMinRelevance()) {
                scored.add(new ScoredPacket(combinedScore, packet));
            }
        }

        // 4. 按分数降序排序
        scored.sort((a, b) -> Double.compare(b.score, a.score));

        // 5. 贪心选择：按分数从高到低填充，直到达到 token 上限
        List<ContextPacket> selected = new ArrayList<>(highPriority);
        int currentTokens = highPriorityTokens;

        for (ScoredPacket sp : scored) {
            ContextPacket packet = sp.packet;
            if (currentTokens + packet.getTokenCount() <= availableTokens) {
                selected.add(packet);
                currentTokens += packet.getTokenCount();
            } else {
                // Token 预算已满
                break;
            }
        }

        log.info("[ContextBuilder] 选择完成: {} 个包, 共 {} tokens", selected.size(), currentTokens);
        return selected;
    }

    // ==================== 步骤 3: Structure ====================

    /**
     * 将选中的信息包组织成结构化的上下文模板。
     * <p>
     * 对应 Python: {@code ContextBuilder._structure()}
     */
    protected String structure(List<ContextPacket> selectedPackets, String userQuery) {
        // 按类型分组
        List<String> systemInstructions = new ArrayList<>();
        List<String> evidence = new ArrayList<>();
        List<String> context = new ArrayList<>();

        for (ContextPacket packet : selectedPackets) {
            String type = packet.getType();
            switch (type) {
                case "system_instruction":
                    systemInstructions.add(packet.getContent());
                    break;
                case "rag_result":
                case "knowledge":
                    evidence.add(packet.getContent());
                    break;
                default:
                    context.add(packet.getContent());
                    break;
            }
        }

        // 构建结构化模板
        List<String> sections = new ArrayList<>();

        // [Role & Policies]
        if (!systemInstructions.isEmpty()) {
            sections.add("[Role & Policies]\n" + String.join("\n", systemInstructions));
        }

        // [Task]
        sections.add("[Task]\n" + userQuery);

        // [Evidence]
        if (!evidence.isEmpty()) {
            sections.add("[Evidence]\n" + String.join("\n---\n", evidence));
        }

        // [Context]
        if (!context.isEmpty()) {
            sections.add("[Context]\n" + String.join("\n", context));
        }

        // [Output]
        sections.add("[Output]\n请基于以上信息，提供准确、有据的回答。");

        return String.join("\n\n", sections);
    }

    // ==================== 步骤 4: Compress ====================

    /**
     * 压缩超限的上下文。
     * <p>
     * 对应 Python: {@code ContextBuilder._compress()}
     */
    protected String compress(String context) {
        if (context == null || context.isEmpty()) {
            return context;
        }

        int maxTokensConfig = config.getMaxTokens();
        int currentTokens = countTokens(context);

        if (currentTokens <= maxTokensConfig) {
            return context; // 无需压缩
        }

        log.info("[ContextBuilder] 上下文超限 ({} > {}), 执行压缩", currentTokens, maxTokensConfig);

        // 分区压缩：保持结构完整性
        String[] sections = context.split("\n\n");
        List<String> compressedSections = new ArrayList<>();
        int currentTotal = 0;

        for (String section : sections) {
            int sectionTokens = countTokens(section);

            if (currentTotal + sectionTokens <= maxTokensConfig) {
                // 完整保留
                compressedSections.add(section);
                currentTotal += sectionTokens;
            } else {
                // 部分保留
                int remainingTokens = maxTokensConfig - currentTotal;
                if (remainingTokens > 50) { // 至少保留 50 tokens
                    String truncated = truncateText(section, remainingTokens);
                    compressedSections.add(truncated + "\n[... 内容已压缩 ...]");
                }
                break;
            }
        }

        String compressed = String.join("\n\n", compressedSections);
        int finalTokens = countTokens(compressed);
        log.info("[ContextBuilder] 压缩完成: {} -> {} tokens", currentTokens, finalTokens);
        return compressed;
    }

    // ==================== 评分算法 ====================

    /**
     * 计算内容与查询的相关性（Jaccard 相似度）。
     * <p>
     * 对应 Python: {@code ContextBuilder._calculate_relevance()}
     */
    protected double calculateRelevance(String content, String query) {
        if (content == null || query == null || query.isBlank()) {
            return 0.0;
        }

        // 分词（简单切分）
        Set<String> contentWords = tokenize(content);
        Set<String> queryWords = tokenize(query);

        if (queryWords.isEmpty()) {
            return 0.0;
        }

        // Jaccard 相似度
        Set<String> intersection = new HashSet<>(contentWords);
        intersection.retainAll(queryWords);

        Set<String> union = new HashSet<>(contentWords);
        union.addAll(queryWords);

        return union.isEmpty() ? 0.0 : (double) intersection.size() / union.size();
    }

    /**
     * 计算时间新近性分数（指数衰减模型）。
     * <p>
     * 对应 Python: {@code ContextBuilder._calculate_recency()}
     */
    protected double calculateRecency(LocalDateTime timestamp) {
        if (timestamp == null) {
            return 0.5;
        }

        long ageHours = Duration.between(timestamp, LocalDateTime.now()).toHours();
        if (ageHours < 0) {
            return 1.0; // 未来时间戳视为最新
        }

        // 指数衰减：24小时内保持高分，之后逐渐衰减
        double decayFactor = 0.1;
        double recencyScore = Math.exp(-decayFactor * ageHours / 24.0);

        return Math.max(0.1, Math.min(1.0, recencyScore));
    }

    // ==================== 工具方法 ====================

    /**
     * 估算文本的 token 数量。
     */
    private int countTokens(String text) {
        return tokenCounter.countText(text);
    }

    /**
     * 截断文本到指定 token 数量。
     */
    private String truncateText(String text, int maxTokens) {
        if (text == null || text.isEmpty() || maxTokens <= 0) {
            return "";
        }

        // 按字符比例估算
        int currentTokens = countTokens(text);
        if (currentTokens <= maxTokens) {
            return text;
        }

        double charPerToken = currentTokens > 0 ? (double) text.length() / currentTokens : 4.0;
        int maxChars = (int) (maxTokens * charPerToken);
        if (maxChars >= text.length()) {
            return text;
        }

        // 尽量在句子边界截断
        int cutPos = maxChars;
        // 向前查找最近的句号或换行
        for (int i = maxChars; i > Math.max(0, maxChars - 200); i--) {
            char c = text.charAt(i);
            if (c == '。' || c == '\n' || c == '.' || c == '！' || c == '？') {
                cutPos = i + 1;
                break;
            }
        }

        return text.substring(0, cutPos);
    }

    /**
     * 简单分词。
     */
    private Set<String> tokenize(String text) {
        // 按空白字符和标点分割
        String[] words = text.toLowerCase()
                .replaceAll("[\\p{P}\\p{S}]", " ")
                .split("\\s+");
        return Arrays.stream(words)
                .filter(w -> !w.isEmpty() && w.length() > 1) // 过滤单字符
                .collect(Collectors.toSet());
    }

    // ==================== 结果解析 ====================

    /**
     * 解析记忆检索结果为 ContextPacket 列表。
     */
    private List<ContextPacket> parseMemoryResults(ToolResponse response) {
        List<ContextPacket> packets = new ArrayList<>();
        if (response == null || !response.isSuccess()) {
            return packets;
        }

        String text = response.getText();
        if (text == null || text.isBlank()) {
            return packets;
        }

        // 从文本中提取记忆条目（简单解析）
        String[] lines = text.split("\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || !trimmed.matches("^\\d+\\..*")) {
                continue;
            }
            // 移除序号前缀 "1. [类型] "
            String content = trimmed.replaceAll("^\\d+\\.\\s*\\[?\\w*\\]?\\s*", "").trim();
            if (!content.isEmpty()) {
                packets.add(ContextPacket.builder()
                        .content(content)
                        .timestamp(LocalDateTime.now())
                        .tokenCount(countTokens(content))
                        .relevanceScore(0.5)
                        .putMetadata("type", "memory")
                        .build());
            }
        }

        // 如果结果包含结构化数据，优先使用
        Map<String, Object> data = response.getData();
        if (data != null && data.containsKey("results")) {
            // 有结构化结果，不用字符串解析
            // 但目前 MemoryTool 的 search 返回非结构化文本，此处分支持保留
        }

        return packets;
    }

    /**
     * 解析 RAG 检索结果为 ContextPacket 列表。
     */
    private List<ContextPacket> parseRagResults(ToolResponse response) {
        List<ContextPacket> packets = new ArrayList<>();
        if (response == null || !response.isSuccess()) {
            return packets;
        }

        // 优先使用结构化数据
        Map<String, Object> data = response.getData();
        if (data != null && data.containsKey("results")) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> results = (List<Map<String, Object>>) data.get("results");
            if (results != null) {
                for (Map<String, Object> result : results) {
                    String id = String.valueOf(result.getOrDefault("id", ""));
                    Object scoreObj = result.get("score");
                    double score = scoreObj instanceof Number n ? n.doubleValue() : 0.5;
                    String preview = String.valueOf(result.getOrDefault("preview", ""));
                    String heading = String.valueOf(result.getOrDefault("heading_path", ""));
                    String source = String.valueOf(result.getOrDefault("source", ""));

                    String content = preview;
                    if (!heading.isBlank()) {
                        content = "[" + heading + "] " + content;
                    }

                    packets.add(ContextPacket.builder()
                            .content(content)
                            .timestamp(LocalDateTime.now())
                            .tokenCount(countTokens(content))
                            .relevanceScore(score)
                            .putMetadata("type", "rag_result")
                            .putMetadata("source", source)
                            .putMetadata("chunk_id", id)
                            .build());
                }
                return packets;
            }
        }

        // 兜底：从文本解析
        String text = response.getText();
        if (text != null && !text.isBlank()) {
            packets.add(ContextPacket.builder()
                    .content(text)
                    .timestamp(LocalDateTime.now())
                    .tokenCount(countTokens(text))
                    .relevanceScore(0.5)
                    .putMetadata("type", "rag_result")
                    .build());
        }

        return packets;
    }

    // ==================== 结果解析 ====================

    /**
     * 解析笔记检索结果为 ContextPacket 列表。
     */
    private List<ContextPacket> parseNoteResults(ToolResponse response) {
        List<ContextPacket> packets = new ArrayList<>();
        if (response == null || !response.isSuccess()) {
            return packets;
        }

        Map<String, Object> data = response.getData();
        if (data != null && data.containsKey("results")) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> results = (List<Map<String, Object>>) data.get("results");
            if (results != null) {
                for (Map<String, Object> result : results) {
                    String content = String.valueOf(result.getOrDefault("content", ""));
                    String title = String.valueOf(result.getOrDefault("title", ""));
                    String noteType = String.valueOf(result.getOrDefault("type", "general"));

                    if (content.isBlank()) continue;

                    String fullContent = "[笔记:" + title + "]\n" + content;

                    packets.add(ContextPacket.builder()
                            .content(fullContent)
                            .timestamp(LocalDateTime.now())
                            .tokenCount(countTokens(fullContent))
                            .relevanceScore(0.75)
                            .putMetadata("type", "note")
                            .putMetadata("note_type", noteType)
                            .putMetadata("note_title", title)
                            .build());
                }
            }
        }

        return packets;
    }

    // ==================== 内部类 ====================

    /**
     * 带分数的信息包（用于排序）。
     */
    private static class ScoredPacket {
        final double score;
        final ContextPacket packet;

        ScoredPacket(double score, ContextPacket packet) {
            this.score = score;
            this.packet = packet;
        }
    }

    // ==================== Getters ====================

    public ContextConfig getConfig() { return config; }
    public TokenCounter getTokenCounter() { return tokenCounter; }
}
