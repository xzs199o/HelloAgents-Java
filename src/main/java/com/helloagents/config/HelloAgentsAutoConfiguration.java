package com.helloagents.config;

import com.helloagents.agents.MySimpleAgent;
import com.helloagents.agents.PlanSolveAgent;
import com.helloagents.agents.ReActAgent;
import com.helloagents.agents.ReflectionAgent;
import com.helloagents.agents.SimpleAgent;
import com.helloagents.context.HistoryStore;
import com.helloagents.context.InMemoryHistoryStore;
import com.helloagents.core.config.HelloAgentsConfig;
import com.helloagents.core.config.LLMProvidersProperties;
import com.helloagents.core.llm.HelloAgentsLLM;
import com.helloagents.core.llm.LLMRegistry;
import com.helloagents.memory.MemoryManager;
import com.helloagents.memory.config.MemoryConfig;
import com.helloagents.repository.*;
import com.helloagents.repository.mapper.EpisodeMapper;
import com.helloagents.memory.storage.DocumentStore;
import com.helloagents.memory.storage.GraphStore;
import com.helloagents.memory.storage.VectorStore;
import com.helloagents.tools.CircuitBreaker;
import com.helloagents.tools.ToolRegistry;
import com.helloagents.memory.prompt.MemorySystemPrompt;
import com.helloagents.tools.builtin.CalculatorTool;
import com.helloagents.tools.builtin.MemoryTool;
import com.helloagents.tools.builtin.ReadTool;
import com.helloagents.tools.builtin.WriteTool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

/**
 * HelloAgents Spring Boot 自动配置。
 * <p>
 * 自动创建 HelloAgentsLLM、ToolRegistry、CircuitBreaker 等核心 Bean。
 */
@Configuration
@EnableConfigurationProperties({HelloAgentsConfig.class, LLMProvidersProperties.class})
public class HelloAgentsAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(HelloAgentsAutoConfiguration.class);

    /**
     * 创建 LLM 注册表（管理多个模型提供商）。
     */
    @Bean
    public LLMRegistry llmRegistry(LLMProvidersProperties properties) {
        return new LLMRegistry(properties);
    }

    /**
     * 创建熔断器。
     */
    @Bean
    public CircuitBreaker circuitBreaker(HelloAgentsConfig config) {
        var cbConfig = config.getCircuitBreaker();
        return new CircuitBreaker(
                cbConfig.getFailureThreshold(),
                cbConfig.getRecoveryTimeout() * 1000L,
                cbConfig.isEnabled()
        );
    }

    /**
     * 创建工具注册表，并注册内置工具。
     */
    @Bean
    public ToolRegistry toolRegistry(CircuitBreaker circuitBreaker) {
        ToolRegistry registry = new ToolRegistry(circuitBreaker);

        // 注册内置工具
        registry.registerTool(new CalculatorTool());
        registry.registerTool(new ReadTool());
        registry.registerTool(new WriteTool());

        log.info("🔧 ToolRegistry 初始化完成，已注册 {} 个内置工具", registry.listTools().size());
        return registry;
    }

    /**
     * 创建内存版历史存储 Bean（单例）。
     * <p>
     * 所有 Agent 共享此存储，按 userId 隔离消息历史。
     */
    @Bean
    public HistoryStore historyStore() {
        log.info("📚 初始化 InMemoryHistoryStore");
        return new InMemoryHistoryStore();
    }

    /**
     * 创建默认的 SimpleAgent Bean（含 HistoryStore）。
     */
    @Bean
    public SimpleAgent simpleAgent(ToolRegistry toolRegistry,
                                   HistoryStore historyStore,
                                   HelloAgentsConfig config,
                                   LLMRegistry llmRegistry) {
        HelloAgentsLLM llm = llmRegistry.getDefault();
        log.info("🤖 初始化 SimpleAgent Bean (default model: {})", llm.getModel());
        String simplePrompt = "你是一个智能助手，可以使用工具来完成任务。"
                + MemorySystemPrompt.getMemoryPrompt();
        return new SimpleAgent("simple-agent", llm, simplePrompt, config, toolRegistry,
                true, 3, historyStore);
    }

    /**
     * 创建默认的 ReActAgent Bean（含 HistoryStore）。
     */
    @Bean
    public ReActAgent reActAgent(ToolRegistry toolRegistry,
                                 HistoryStore historyStore,
                                 HelloAgentsConfig config,
                                 LLMRegistry llmRegistry) {
        HelloAgentsLLM llm = llmRegistry.getDefault();
        log.info("🤖 初始化 ReActAgent Bean (default model: {})", llm.getModel());
        // ReAct使用自己的默认提示词，追加简短记忆说明
        String reactPrompt = ReActAgent.DEFAULT_REACT_SYSTEM_PROMPT
                + MemorySystemPrompt.getShortMemoryPrompt();
        return new ReActAgent("react-agent", llm, reactPrompt, config, toolRegistry, 5, historyStore);
    }

    /**
     * 创建默认的 ReflectionAgent Bean（含 HistoryStore）。
     */
    @Bean
    public ReflectionAgent reflectionAgent(ToolRegistry toolRegistry,
                                           HistoryStore historyStore,
                                           HelloAgentsConfig config,
                                           LLMRegistry llmRegistry) {
        HelloAgentsLLM llm = llmRegistry.getDefault();
        log.info("🤖 初始化 ReflectionAgent Bean (default model: {})", llm.getModel());
        String reflectPrompt = ReflectionAgent.DEFAULT_REFLECTION_SYSTEM_PROMPT
                + MemorySystemPrompt.getShortMemoryPrompt();
        return new ReflectionAgent("reflection-agent", llm, reflectPrompt, config, toolRegistry,
                3, true, 3, historyStore);
    }

    /**
     * 创建默认的 PlanSolveAgent Bean（含 HistoryStore）。
     */
    @Bean
    public PlanSolveAgent planSolveAgent(ToolRegistry toolRegistry,
                                         HistoryStore historyStore,
                                         HelloAgentsConfig config,
                                         LLMRegistry llmRegistry) {
        HelloAgentsLLM llm = llmRegistry.getDefault();
        log.info("🤖 初始化 PlanSolveAgent Bean (default model: {})", llm.getModel());
        String planPrompt = PlanSolveAgent.DEFAULT_EXECUTOR_PROMPT
                + MemorySystemPrompt.getMemoryPrompt();
        return new PlanSolveAgent("plan-agent", llm, planPrompt, config, toolRegistry,
                true, 3, historyStore);
    }

    /**
     * 创建默认的 LLM 实例 Bean。
     */
    @Bean
    public HelloAgentsLLM helloAgentsLLM(LLMRegistry llmRegistry) {
        return llmRegistry.getDefault();
    }

    /**
     * 创建默认的 MySimpleAgent Bean（含 HistoryStore、工具注册）。
     */
    @Bean
    public MySimpleAgent mySimpleAgent(ToolRegistry toolRegistry,
                                       HistoryStore historyStore,
                                       HelloAgentsConfig config,
                                       LLMRegistry llmRegistry) {
        HelloAgentsLLM llm = llmRegistry.getDefault();
        log.info("🤖 初始化 MySimpleAgent Bean (default model: {})", llm.getModel());
        String myPrompt = "你是一个友好的AI助手，可以使用工具来帮助用户。"
                + MemorySystemPrompt.getMemoryPrompt();
        return new MySimpleAgent("my-agent", llm, myPrompt,
                config, toolRegistry, true, historyStore);
    }

    // ==================== 记忆系统 Bean ====================

    /**
     * 创建 MemoryConfig 配置 Bean。
     */
    @Bean
    public MemoryConfig memoryConfig() {
        return new MemoryConfig();
    }

    /**
     * 创建 MySQL 文档存储（情景记忆结构化数据）。
     */
    @Bean
    public DocumentStore documentStore(EpisodeMapper episodeMapper) {
        MySQLDocumentStore store = new MySQLDocumentStore(episodeMapper);
        store.initialize();
        log.info("🗄️ 文档存储: MySQL (hello_agents.episodes)");
        return store;
    }

    /**
     * 创建 Spring Data Neo4j 图存储（语义记忆知识图谱）。
     */
    @Bean
    public GraphStore graphStore(MemoryNodeRepository memoryNodeRepo,
                                  EntityNodeRepository entityNodeRepo) {
        SpringDataNeo4jGraphStore store = new SpringDataNeo4jGraphStore(
                memoryNodeRepo, entityNodeRepo);
        store.initialize();
        log.info("🔗 图存储: Spring Data Neo4j");
        return store;
    }

    /**
     * 创建记忆管理器（含 MySQL + Neo4j + Qdrant 完整存储）。
     */
    @Bean
    public MemoryManager memoryManager(MemoryConfig memoryConfig,
                                        DocumentStore documentStore,
                                        GraphStore graphStore) {
        // 构建向量存储
        Map<String, VectorStore> vectorStores = MemoryManager.createDefaultVectorStores(memoryConfig);

        // 使用完整构造函数注入所有存储后端
        return new MemoryManager(
                memoryConfig,
                "default_user",
                true,   // enableWorking
                true,   // enableEpisodic
                true,   // enableSemantic
                true,   // enablePerceptual
                MemoryManager.createDefaultEmbedding(memoryConfig),
                documentStore,
                vectorStores,
                graphStore
        );
    }

    /**
     * 创建记忆工具（注册到 ToolRegistry 中）。
     */
    @Bean
    public MemoryTool memoryTool(MemoryManager memoryManager,
                                  ToolRegistry toolRegistry) {
        MemoryTool tool = new MemoryTool(memoryManager);
        toolRegistry.registerTool(tool);
        log.info("🧠 记忆工具已注册到 ToolRegistry");
        return tool;
    }
}
