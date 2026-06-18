package com.helloagents.agents;

import com.helloagents.context.HistoryManager;
import com.helloagents.context.HistoryStore;
import com.helloagents.context.InMemoryHistoryStore;
import com.helloagents.context.ObservationTruncator;
import com.helloagents.context.TokenCounter;
import com.helloagents.core.config.HelloAgentsConfig;
import com.helloagents.core.config.LlmConfigProperties;
import com.helloagents.core.llm.HelloAgentsLLM;
import com.helloagents.core.message.Message;
import com.helloagents.observability.TraceLogger;
import com.helloagents.session.SessionStore;
import com.helloagents.tools.ToolRegistry;
import lombok.Data;
import org.springframework.util.CollectionUtils;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Agent 抽象基类 — 所有 Agent 类型的统一接口。
 * <p>
 * 对应 Python: {@code hello_agents/core/agent.py Agent}
 * <p>
 * 集成能力：
 * <ul>
 *   <li>HistoryManager: 历史管理与压缩</li>
 *   <li>TokenCounter: Token 计数</li>
 *   <li>ObservationTruncator: 工具输出截断</li>
 *   <li>TraceLogger: 可观测性（JSONL + HTML）</li>
 *   <li>ToolRegistry: 工具管理（可选）</li>
 *   <li>SessionStore: 会话持久化（可选）</li>
 * </ul>
 */
@Data
public abstract class Agent {

    private String name;
    private HelloAgentsLLM llm;
    private String systemPrompt;
    private HelloAgentsConfig config;
    private ToolRegistry toolRegistry;

    /** 历史存储final （可选）— 注入后可实现按 userId 隔离的历史管理 */
    private HistoryStore historyStore;

    // 上下文工程组件
    private HistoryManager historyManager;
    private TokenCounter tokenCounter;
    private ObservationTruncator truncator;

    // 可观测性
    private TraceLogger traceLogger;

    // 会话持久化
    private SessionStore sessionStore;

    // 会话元数据
    private Map<String, Object> sessionMetadata = new LinkedHashMap<>();
    private LocalDateTime startTime;

    /**
     * 向后兼容构造器 — 使用默认的 InMemoryHistoryStore。
     */
    protected Agent(String name, HelloAgentsLLM llm, String systemPrompt,
                    HelloAgentsConfig config, ToolRegistry toolRegistry) {
        this(name, llm, systemPrompt, config, toolRegistry, new InMemoryHistoryStore());
    }

    /**
     * @param historyStore 历史存储。传入时，Agent 按 userId 隔离历史；
     *                     也可传入 InMemoryHistoryStore 使用内存存储。
     */
    protected Agent(String name, HelloAgentsLLM llm, String systemPrompt,
                    HelloAgentsConfig config, ToolRegistry toolRegistry,
                    HistoryStore historyStore) {
        this.name = name;
        this.llm = llm;
        this.systemPrompt = systemPrompt;
        this.config = config;
        this.toolRegistry = toolRegistry;
        this.historyStore = historyStore;

        // 上下文工程
        this.historyManager = new HistoryManager(
                this.config.getContext().getMinRetainRounds(),
                this.config.getContext().getCompressionThreshold()
        );
        this.tokenCounter = new TokenCounter(llm.getModel());
        this.truncator = new ObservationTruncator(
                this.config.getContext().getToolOutputMaxLines(),
                this.config.getContext().getToolOutputMaxBytes(),
                this.config.getContext().getToolOutputTruncateDirection(),
                "tool-output"
        );

        // 可观测性
        if (this.config.getObservability().isTraceEnabled()) {
            this.traceLogger = new TraceLogger(
                    this.config.getObservability().getTraceDir(),
                    this.config.getObservability().isTraceSanitize()
            );
            this.traceLogger.logEvent("session_start", Map.of(
                    "agent_name", name,
                    "agent_type", getClass().getSimpleName()
            ));
        }

        // 会话持久化
        if (this.config.getSession().isEnabled()) {
            this.sessionStore = new SessionStore(this.config.getSession().getSessionDir());
        }

        this.sessionMetadata.put("created_at", LocalDateTime.now().toString());
        this.sessionMetadata.put("total_tokens", 0);
        this.sessionMetadata.put("total_steps", 0);
        this.startTime = LocalDateTime.now();
    }

    // ==================== 抽象方法 ====================

    /**
     * 运行 Agent（按 userId 隔离历史）。
     * <p>
     * 必须提供 userId，历史按 userId 通过 HistoryStore 隔离。
     *
     * @param sessionId 会话标识
     * @param inputText 用户输入
     * @return 最终回复
     */
    public abstract String run(String sessionId, String inputText);

    // ==================== 历史管理 ====================

    /**
     * 按 sessionId 追加消息（使用 HistoryStore）。
     */
    public void addMessage(String sessionId, Message message) {
        historyStore.append(sessionId, message);
    }

    /**
     * 按 sessionId 获取历史（使用 HistoryStore）。
     */
    public List<Message> getHistory(String sessionId) {
        List<Message>  msgList = historyStore.load(sessionId);
        return CollectionUtils.isEmpty(msgList) ? new ArrayList<>() : msgList;
    }

    /**
     * 按 sessionId 清空历史（使用 HistoryStore）。
     */
    public void clearHistory(String sessionId) {
        if (historyStore != null) {
            historyStore.clear(sessionId);
        } else {
            historyManager.clear();
        }
    }

    // ==================== 消息构建 ====================

    /**
     * 按 userId 构建消息列表（使用 HistoryStore）。
     */
    protected List<Map<String, Object>> buildMessages(String sessionId, String inputText) {
        List<Message> history;
        if (historyStore != null) {
            history = historyStore.load(sessionId);
        } else {
            history = historyManager.getHistory();
        }
        return buildMessages(sessionId, inputText, history);
    }

    private List<Map<String, Object>> buildMessages(String sessionId, String inputText, List<Message> history) {
        List<Map<String, Object>> messages = new ArrayList<>();

        // 系统提示词
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            messages.add(Map.of("role", "system", "content", systemPrompt));
        }

        // 历史消息
        for (Message msg : history) {
            messages.add(msg.toDict());
        }

        // 当前用户输入
        messages.add(Map.of("role", "user", "content", inputText));

        return messages;
    }

    /**
     * 构建工具 schemas。
     */
    protected List<Map<String, Object>> buildToolSchemas() {
        if (toolRegistry == null) return new ArrayList<>();
        return toolRegistry.getAllToolSchemas();
    }

    /**
     * 执行工具调用并返回结果文本。
     */
    protected String executeToolCall(String toolName, Map<String, Object> arguments) {
        if (toolRegistry == null) {
            return "错误: 未注册工具注册表";
        }

        var response = toolRegistry.executeTool(toolName, arguments);
        return response.getText();
    }

    /**
     * 保存会话（用于异常或中断时的自动保存）。
     *
     * @param sessionId   会话标识
     * @param sessionName 会话名称
     */
    public String saveSession(String sessionId, String sessionName) {
        if (sessionStore == null) return null;

        List<Map<String, Object>> historyDicts = new ArrayList<>();
        for (Message msg : getHistory(sessionId)) {
            historyDicts.add(msg.toDict());
        }

        Map<String, Object> agentConfig = new LinkedHashMap<>();
        agentConfig.put("name", name);
        agentConfig.put("llm_model", llm.getModel());
        agentConfig.put("agent_type", getClass().getSimpleName());

        sessionMetadata.put("total_tokens", tokenCounter.countMessages(getHistory(sessionId)));

        return sessionStore.save(
                agentConfig,
                historyDicts,
                "",
                new java.util.LinkedHashMap<>(),
                sessionMetadata,
                sessionName
        );
    }
}
