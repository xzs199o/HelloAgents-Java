package com.helloagents.memory;

import com.helloagents.memory.config.MemoryConfig;
import com.helloagents.memory.embedding.EmbeddingService;
import com.helloagents.memory.embedding.OllamaEmbedding;
import com.helloagents.memory.embedding.TFIDFEmbedding;
import com.helloagents.memory.retriever.MemoryRetriever;
import com.helloagents.memory.storage.*;
import com.helloagents.memory.store.MemoryStore;
import com.helloagents.memory.type.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 记忆管理器 — 记忆系统的核心协调者，管理四种记忆类型并提供统一操作接口。
 * <p>
 * 对应 Python: {@code hello_agents/memory/manager.py MemoryManager}
 * <p>
 * 架构：
 * <pre>
 * MemoryManager
 *   ├── MemoryConfig          — 配置
 *   ├── MemoryStore           — 内存缓存层
 *   ├── MemoryRetriever       — 检索器
 *   ├── EmbeddingService      — 嵌入服务（Ollama / TF-IDF）
 *   ├── WorkingMemory         — 工作记忆（纯内存）
 *   ├── EpisodicMemory        — 情景记忆（SQLite + Qdrant）
 *   ├── SemanticMemory        — 语义记忆（Neo4j + Qdrant）
 *   └── PerceptualMemory      — 感知记忆（多 Qdrant 集合）
 * </pre>
 */
public class MemoryManager {

    private static final Logger log = LoggerFactory.getLogger(MemoryManager.class);

    private final MemoryConfig config;
    private final String userId;
    private final MemoryStore store;
    private final MemoryRetriever retriever;
    private final EmbeddingService embeddingService;

    /** 各类型记忆模块 */
    private final Map<String, BaseMemory> memoryTypes;

    /** 基础 Memory 对象索引（供 MemoryTool 兼容） */
    private final Map<String, Memory> legacyIndex;

    public MemoryManager() {
        this(new MemoryConfig(), "default_user", true, true, true, false);
    }

    /**
     * 简化构造函数 — 自动创建存储后端。
     */
    public MemoryManager(MemoryConfig config, String userId,
                         boolean enableWorking, boolean enableEpisodic,
                         boolean enableSemantic, boolean enablePerceptual) {
        this(config, userId, enableWorking, enableEpisodic, enableSemantic, enablePerceptual,
                createDefaultEmbedding(config),
                createDefaultDocumentStore(config),
                createDefaultVectorStores(config),
                createDefaultGraphStore(config));
    }

    /**
     * 完整构造函数 — 可注入所有存储后端。
     */
    public MemoryManager(MemoryConfig config, String userId,
                         boolean enableWorking, boolean enableEpisodic,
                         boolean enableSemantic, boolean enablePerceptual,
                         EmbeddingService embeddingService,
                         DocumentStore documentStore,
                         Map<String, VectorStore> vectorStores,
                         GraphStore graphStore) {
        this.config = config != null ? config : new MemoryConfig();
        this.userId = userId != null ? userId : "default_user";
        this.store = new MemoryStore(this.config);
        this.retriever = new MemoryRetriever(this.store, this.config, embeddingService);
        this.embeddingService = embeddingService;
        this.memoryTypes = new LinkedHashMap<>();
        this.legacyIndex = new HashMap<>();

        if (enableWorking) {
            memoryTypes.put("working", new WorkingMemory(this.config, this.store));
            log.info("  ✅ 工作记忆 (WorkingMemory) — 纯内存/TTL");
        }
        if (enableEpisodic) {
            VectorStore episodicVs = vectorStores != null ? vectorStores.get("episodic") : null;
            memoryTypes.put("episodic", new EpisodicMemory(this.config, this.store,
                    documentStore, episodicVs, embeddingService));
            log.info("  ✅ 情景记忆 (EpisodicMemory) — SQLite+Qdrant{}",
                    episodicVs != null ? " ✅" : " ⚠️ 纯内存回退");
        }
        if (enableSemantic) {
            VectorStore semanticVs = vectorStores != null ? vectorStores.get("semantic") : null;
            memoryTypes.put("semantic", new SemanticMemory(this.config, this.store,
                    graphStore, semanticVs, embeddingService));
            log.info("  ✅ 语义记忆 (SemanticMemory) — Neo4j+Qdrant{}",
                    graphStore != null ? " ✅" : " ⚠️ 纯内存回退");
        }
        if (enablePerceptual) {
            Map<String, VectorStore> perceptualStores = null;
            if (vectorStores != null) {
                perceptualStores = new LinkedHashMap<>();
                for (String key : new String[]{"perceptual_text", "perceptual_image", "perceptual_audio"}) {
                    if (vectorStores.containsKey(key)) {
                        perceptualStores.put(key, vectorStores.get(key));
                    }
                }
            }
            memoryTypes.put("perceptual", new PerceptualMemory(this.config, this.store,
                    perceptualStores, embeddingService));
            log.info("  ✅ 感知记忆 (PerceptualMemory) — 多Qdrant集合{}",
                    perceptualStores != null ? " ✅" : " ⚠️ 纯内存回退");
        }

        log.info("🧠 MemoryManager 初始化完成 | user={} | 嵌入: {} | 已启用: {}",
                this.userId,
                embeddingService != null ? embeddingService.getProviderName() : "无",
                String.join(", ", memoryTypes.keySet()));
    }

    // ==================== 默认存储后端工厂方法 ====================

    /**
     * 创建默认嵌入服务（Ollama 优先，失败时 TF-IDF 兜底）。
     */
    public static EmbeddingService createDefaultEmbedding(MemoryConfig config) {
        EmbeddingService primary = new OllamaEmbedding(
                "http://localhost:11434", "nomic-embed-text", config.getTextVectorDim());
        if (primary.isAvailable()) {
            log.info("🧬 嵌入服务: Ollama ({})", primary.getProviderName());
            return primary;
        }
        log.warn("🧬 Ollama 不可用，回退到 TF-IDF 嵌入");
        return new TFIDFEmbedding(config.getTextVectorDim());
    }

    /**
     * 创建默认文档存储 — 由 Spring 自动配置注入。
     */
    private static DocumentStore createDefaultDocumentStore(MemoryConfig config) {
        // 通过完整构造函数注入: new MemoryManager(..., documentStore, ..., graphStore, ...)
        return null;
    }

    /**
     * 创建默认向量存储（Qdrant 集合）。
     */
    public static Map<String, VectorStore> createDefaultVectorStores(MemoryConfig config) {
        Map<String, VectorStore> stores = new LinkedHashMap<>();
        try {
            // 情景记忆集合
            stores.put("episodic", new QdrantVectorStore(
                    config.getQdrantUrl(), "episodes", config.getTextVectorDim(), config.getQdrantApiKey()));
            // 语义记忆集合
            stores.put("semantic", new QdrantVectorStore(
                    config.getQdrantUrl(), "semantic_memories", config.getTextVectorDim(), config.getQdrantApiKey()));
            // 感知记忆集合（按模态分离）
            stores.put("perceptual_text", new QdrantVectorStore(
                    config.getQdrantUrl(), "perceptual_text", config.getTextVectorDim(), config.getQdrantApiKey()));
            stores.put("perceptual_image", new QdrantVectorStore(
                    config.getQdrantUrl(), "perceptual_image", config.getImageVectorDim(), config.getQdrantApiKey()));
            stores.put("perceptual_audio", new QdrantVectorStore(
                    config.getQdrantUrl(), "perceptual_audio", config.getAudioVectorDim(), config.getQdrantApiKey()));
            log.info("📦 向量存储: Qdrant (5 collections)");
        } catch (Exception e) {
            log.warn("📦 Qdrant 初始化失败: {}", e.getMessage());
        }
        return stores.isEmpty() ? null : stores;
    }

    /**
     * 创建默认图存储 — 由 Spring 自动配置注入，此处返回 null 表示未配置。
     */
    private static GraphStore createDefaultGraphStore(MemoryConfig config) {
        // Spring Data Neo4j 仓库由 Spring 管理，不能在静态工厂中创建
        // 请通过完整构造函数注入: new MemoryManager(..., graphStore)
        return null;
    }

    // ==================== 增 ====================

    /**
     * 添加记忆（通过对应类型模块）。
     */
    public String addMemory(String content, MemoryType memoryType, double importance,
                            Map<String, Object> metadata, boolean autoClassify) {
        // 构建 MemoryItem
        String sessionId = metadata != null ? (String) metadata.get("session_id") : null;

        MemoryItem item = MemoryItem.builder()
                .content(content)
                .memoryType(memoryType)
                .importance(importance)
                .sessionId(sessionId)
                .userId(this.userId)
                .metadata(metadata)
                .build();

        // 通过对应类型模块添加
        BaseMemory module = memoryTypes.get(memoryType.getCode());
        if (module != null) {
            module.add(item);
        } else {
            store.add(item);
        }

        // 同步到 legacy 索引
        legacyIndex.put(item.getId(), item.toMemory());

        log.debug("📝 添加记忆: type={}, importance={:.2f}, id={}",
                memoryType.getCode(), importance, item.getId().substring(0, 8));
        return item.getId();
    }

    public String addMemory(String content, MemoryType memoryType, double importance,
                            Map<String, Object> metadata) {
        return addMemory(content, memoryType, importance, metadata, false);
    }

    // ==================== 删 ====================

    public boolean removeMemory(String memoryId) {
        boolean result = store.remove(memoryId);
        legacyIndex.remove(memoryId);
        return result;
    }

    public int forgetMemories(ForgetStrategy strategy, double threshold, int maxAgeDays) {
        int count;
        LocalDateTime now = LocalDateTime.now();

        switch (strategy) {
            case IMPORTANCE_BASED -> {
                // 删除所有类型中重要性低于阈值的记忆
                count = 0;
                for (MemoryType type : MemoryType.values()) {
                    List<MemoryItem> items = store.getByType(type);
                    for (MemoryItem item : items) {
                        if (item.getImportance() < threshold) {
                            store.remove(item.getId());
                            legacyIndex.remove(item.getId());
                            count++;
                        }
                    }
                }
            }
            case TIME_BASED -> {
                count = 0;
                LocalDateTime cutoff = now.minusDays(maxAgeDays);
                for (MemoryType type : MemoryType.values()) {
                    List<MemoryItem> items = store.getByType(type);
                    for (MemoryItem item : items) {
                        if (item.getTimestamp().isBefore(cutoff)) {
                            store.remove(item.getId());
                            legacyIndex.remove(item.getId());
                            count++;
                        }
                    }
                }
            }
            case CAPACITY_BASED -> {
                count = 0;
                for (MemoryType type : MemoryType.values()) {
                    count += store.enforceCapacity(type, config.getWorkingMemoryCapacity());
                }
            }
            default -> count = 0;
        }

        log.info("🧹 已遗忘 {} 条记忆（策略: {}）", count, strategy.getCode());
        return count;
    }

    public int forgetMemories(ForgetStrategy strategy) {
        return switch (strategy) {
            case IMPORTANCE_BASED -> forgetMemories(strategy, 0.2, 0);
            case TIME_BASED -> forgetMemories(strategy, 0.0, 30);
            case CAPACITY_BASED -> forgetMemories(strategy, 0.3, 0);
        };
    }

    // ==================== 改 ====================

    public boolean updateMemory(String memoryId, String content) {
        boolean result = store.update(memoryId, content);
        if (result) {
            store.getById(memoryId).ifPresent(item ->
                    legacyIndex.put(memoryId, item.toMemory()));
        }
        return result;
    }

    // ==================== 查 ====================

    /**
     * 检索记忆 — 使用混合检索策略。
     */
    public List<MemoryItem> retrieveMemories(String query, int limit,
                                             List<MemoryType> memoryTypes, double minImportance) {
        return retriever.retrieve(query, limit, memoryTypes, minImportance, this.userId);
    }

    public List<MemoryItem> retrieveMemories(String query) {
        return retrieveMemories(query, config.getDefaultRetrievalLimit(),
                null, config.getDefaultMinImportance());
    }

    /**
     * 按类型模块检索（使用各类型专用算法）。
     */
    public List<MemoryItem> retrieveByType(String typeCode, String query, int limit,
                                           Map<String, Object> kwargs) {
        BaseMemory module = memoryTypes.get(typeCode);
        if (module != null) {
            // 注入 userId 到 kwargs
            if (kwargs == null) kwargs = new LinkedHashMap<>();
            if (!kwargs.containsKey("user_id")) {
                kwargs.put("user_id", this.userId);
            }
            return module.retrieve(query, limit, kwargs);
        }
        return retrieveMemories(query, limit,
                List.of(MemoryType.fromCode(typeCode)), config.getDefaultMinImportance());
    }

    // ==================== 整合（固化） ====================

    public int consolidateMemories(MemoryType fromType, MemoryType toType, double importanceThreshold) {
        List<MemoryItem> sourceItems = store.getByType(fromType);
        int count = 0;

        for (MemoryItem item : sourceItems) {
            if (item.getImportance() >= importanceThreshold) {
                Map<String, Object> meta = new LinkedHashMap<>(item.getMetadata());
                meta.put("consolidated_from", fromType.getCode());
                meta.put("consolidated_at", LocalDateTime.now().toString());

                MemoryItem consolidated = MemoryItem.builder()
                        .content(item.getContent())
                        .memoryType(toType)
                        .importance(item.getImportance())
                        .timestamp(item.getTimestamp())
                        .sessionId(item.getSessionId())
                        .metadata(meta)
                        .build();

                store.add(consolidated);
                legacyIndex.put(consolidated.getId(), consolidated.toMemory());

                // 从源类型移除
                store.remove(item.getId());
                legacyIndex.remove(item.getId());
                count++;
            }
        }

        log.info("🔄 已整合 {} 条记忆: {} → {}", count, fromType.getCode(), toType.getCode());
        return count;
    }

    // ==================== 统计与摘要 ====================

    public Map<String, Object> getStats() {
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.putAll(store.getTypeCounts());
        stats.put("total_count", store.totalCount());
        stats.put("max_per_type", config.getWorkingMemoryCapacity());

        double avgImportance = 0;
        int total = 0;
        for (MemoryType type : MemoryType.values()) {
            List<MemoryItem> items = store.getByType(type);
            for (MemoryItem item : items) {
                avgImportance += item.getImportance();
                total++;
            }
        }
        stats.put("avg_importance", total > 0
                ? Math.round(avgImportance / total * 100.0) / 100.0
                : 0.0);

        stats.put("enabled_types", List.copyOf(memoryTypes.keySet()));
        stats.put("user_id", userId);
        return stats;
    }

    public String getSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append("📊 记忆系统摘要\n");
        sb.append("=" .repeat(40)).append("\n");
        sb.append("用户: ").append(userId).append("\n\n");

        for (Map.Entry<String, BaseMemory> entry : memoryTypes.entrySet()) {
            String typeCode = entry.getKey();
            MemoryType type = MemoryType.fromCode(typeCode);
            List<MemoryItem> items = store.getByType(type);

            sb.append("【").append(type.getLabel()).append("】(").append(typeCode)
                    .append("): ").append(items.size()).append(" 条\n");

            items.stream()
                    .sorted((a, b) -> Double.compare(b.getImportance(), a.getImportance()))
                    .limit(3)
                    .forEach(m -> sb.append("  • [").append(String.format("%.2f", m.getImportance()))
                            .append("] ").append(m.getPreview(60)).append("\n"));
            sb.append("\n");
        }

        sb.append("总计: ").append(store.totalCount()).append(" 条记忆");
        return sb.toString();
    }

    public int clearAll() {
        int count = store.clearAll();
        legacyIndex.clear();
        log.info("🗑️ 已清空所有记忆，共 {} 条", count);
        return count;
    }

    // ==================== 兼容方法（返回 Memory 对象） ====================

    /**
     * 检索并返回旧版 Memory 对象（兼容 MemoryTool）。
     */
    public List<Memory> retrieveMemoriesAsLegacy(String query, int limit,
                                                  List<MemoryType> memoryTypes, double minImportance) {
        return retrieveMemories(query, limit, memoryTypes, minImportance)
                .stream()
                .map(MemoryItem::toMemory)
                .collect(Collectors.toList());
    }

    /**
     * 按 ID 获取单条记忆（旧版 Memory）。
     */
    public Optional<Memory> getMemoryById(String memoryId) {
        return Optional.ofNullable(legacyIndex.get(memoryId));
    }

    // ==================== 内部枚举 ====================

    public enum ForgetStrategy {
        IMPORTANCE_BASED("importance_based"),
        TIME_BASED("time_based"),
        CAPACITY_BASED("capacity_based");

        private final String code;
        ForgetStrategy(String code) { this.code = code; }
        public String getCode() { return code; }

        public static ForgetStrategy fromCode(String code) {
            for (ForgetStrategy s : values()) {
                if (s.code.equalsIgnoreCase(code)) return s;
            }
            throw new IllegalArgumentException("未知的遗忘策略: " + code);
        }
    }

    // ==================== Getter ====================

    public MemoryConfig getConfig() { return config; }
    public MemoryStore getStore() { return store; }
    public MemoryRetriever getRetriever() { return retriever; }
    public Map<String, BaseMemory> getMemoryTypes() { return Collections.unmodifiableMap(memoryTypes); }
}
