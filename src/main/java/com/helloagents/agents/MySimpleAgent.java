package com.helloagents.agents;

import com.helloagents.context.HistoryStore;
import com.helloagents.context.InMemoryHistoryStore;
import com.helloagents.core.config.HelloAgentsConfig;
import com.helloagents.core.llm.HelloAgentsLLM;
import com.helloagents.core.message.Message;
import com.helloagents.tools.Tool;
import com.helloagents.tools.ToolRegistry;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 自定义简单对话 Agent — 展示如何基于框架基类构建自定义 Agent。
 * <p>
 * 对应 Python: {@code my_simple_agent.py MySimpleAgent}
 * <p>
 * 特性：
 * <ul>
 *   <li>纯对话模式（无工具）</li>
 *   <li>基于 {@code [TOOL_CALL:...]} 文本标记的工具调用</li>
 *   <li>智能参数解析（支持 {@code key=value} 和直接参数）</li>
 *   <li>流式响应支持</li>
 *   <li>动态工具管理</li>
 * </ul>
 */
@Service
public class MySimpleAgent extends SimpleAgent {

    private ToolRegistry toolRegistry;
    private boolean enableToolCalling;

    // ==================== 构造器 ====================

    /**
     * 最简构造器 — 仅需名称和 LLM，其余用默认值。
     */
    public MySimpleAgent(String name, HelloAgentsLLM llm) {
        this(name, llm, null, new HelloAgentsConfig(), null, true, new InMemoryHistoryStore());
    }

    /**
     * 指定名称、LLM 和系统提示词。
     */
    public MySimpleAgent(String name, HelloAgentsLLM llm, String systemPrompt) {
        this(name, llm, systemPrompt, new HelloAgentsConfig(), null, true, new InMemoryHistoryStore());
    }

    /**
     * 完整构造器（含 HistoryStore，可用于 Spring Boot 自动装配）。
     *
     * @param name              Agent 名称
     * @param llm               LLM 客户端
     * @param systemPrompt      系统提示词（可选）
     * @param config            配置对象
     * @param toolRegistry      工具注册表（可选）
     * @param enableToolCalling 是否启用工具调用
     * @param historyStore      历史消息存储
     */
    public MySimpleAgent(String name, HelloAgentsLLM llm, String systemPrompt,
                         HelloAgentsConfig config, ToolRegistry toolRegistry,
                         boolean enableToolCalling,
                         HistoryStore historyStore) {
        super(name, llm, systemPrompt,
                config,
                toolRegistry,
                enableToolCalling && toolRegistry != null,
                3,
                historyStore);
        this.toolRegistry = toolRegistry;
        this.enableToolCalling = enableToolCalling && toolRegistry != null;
        System.out.println("✅ " + name + " 初始化完成，工具调用: "
                + (this.enableToolCalling ? "启用" : "禁用"));
    }

    // ==================== 核心运行方法 ====================

    @Override
    public String run(String sessionId, String inputText) {
        System.out.println("🤖 " + getName() + " 正在处理: " + inputText);

        // 构建消息列表（含增强系统提示词）
        List<Map<String, Object>> messages = buildMessagesWithEnhancedPrompt(sessionId, inputText);

        // 如果没有启用工具调用，使用简单对话逻辑
        if (!enableToolCalling) {
            var response = getLlm().invokeWithTools(messages, List.of(), "none");
            String responseText = response.getContent() != null ? response.getContent() : "";

            addMessage(sessionId, Message.userMessage(inputText));
            addMessage(sessionId, Message.assistantMessage(responseText));
            System.out.println("✅ " + getName() + " 响应完成");
            return responseText;
        }

        // 支持多轮工具调用的逻辑
        return runWithTools(sessionId, messages, inputText, 3);
    }

    // ==================== 系统提示词 ====================

    /**
     * 构建增强的系统提示词消息列表（包含工具信息）。
     */
    private List<Map<String, Object>> buildMessagesWithEnhancedPrompt(String sessionId, String inputText) {
        List<Map<String, Object>> messages = new ArrayList<>();

        // 增强的系统提示词
        messages.add(Map.of("role", "system", "content", getEnhancedSystemPrompt()));

        // 历史消息
        List<Message> history = getHistory(sessionId);
        for (Message msg : history) {
            messages.add(msg.toDict());
        }

        // 当前用户消息
        messages.add(Map.of("role", "user", "content", inputText));

        return messages;
    }

    /**
     * 构建增强的系统提示词，包含工具描述和调用格式说明。
     */
    private String getEnhancedSystemPrompt() {
        String basePrompt = getSystemPrompt() != null ? getSystemPrompt() : "你是一个有用的AI助手。";

        if (!enableToolCalling || toolRegistry == null) {
            return basePrompt;
        }

        String toolsDescription = toolRegistry.getToolsDescription();
        if (toolsDescription == null || toolsDescription.isEmpty()
                || "暂无可用工具".equals(toolsDescription)) {
            return basePrompt;
        }

        StringBuilder sb = new StringBuilder(basePrompt);
        sb.append("\n\n## 可用工具\n");
        sb.append("你可以使用以下工具来帮助回答问题:\n");
        sb.append(toolsDescription).append("\n");

        sb.append("\n## 工具调用格式\n");
        sb.append("当需要使用工具时，请使用以下格式:\n");
        sb.append("`[TOOL_CALL:{tool_name}:{parameters}]`\n");
        sb.append("例如:`[TOOL_CALL:search:Python编程]` 或 `[TOOL_CALL:memory:recall=用户信息]`\n\n");
        sb.append("工具调用结果会自动插入到对话中，然后你可以基于结果继续回答。\n");

        return sb.toString();
    }

    // ==================== 工具调用逻辑 ====================

    /**
     * 支持工具调用的运行逻辑 — 通过文本标记 {@code [TOOL_CALL:...]} 实现多轮工具调用。
     */
    private String runWithTools(String sessionId, List<Map<String, Object>> messages,
                                 String inputText, int maxToolIterations) {
        int currentIteration = 0;
        String finalResponse = "";

        while (currentIteration < maxToolIterations) {
            // 调用 LLM
            var response = getLlm().invokeWithTools(messages, List.of(), "none");
            String responseText = response.getContent() != null ? response.getContent() : "";

            // 检查是否有工具调用
            List<Map<String, String>> toolCalls = parseToolCalls(responseText);

            if (!toolCalls.isEmpty()) {
                System.out.println("🔧 检测到 " + toolCalls.size() + " 个工具调用");

                // 执行所有工具调用并收集结果
                List<String> toolResults = new ArrayList<>();
                String cleanResponse = responseText;

                for (Map<String, String> call : toolCalls) {
                    String result = executeToolCall(call.get("tool_name"), call.get("parameters"));
                    toolResults.add(result);
                    cleanResponse = cleanResponse.replace(call.get("original"), "");
                }

                // 构建包含工具结果的消息
                messages.add(Map.of("role", "assistant", "content", cleanResponse));
                messages.add(Map.of("role", "user", "content",
                        "工具执行结果:\n" + String.join("\n\n", toolResults)
                                + "\n\n请基于这些结果给出完整的回答。"));

                currentIteration++;
                continue;
            }

            // 没有工具调用，这是最终回答
            finalResponse = responseText;
            break;
        }

        // 如果超过最大迭代次数仍未得到最终回答，获取最后一次回答
        if (currentIteration >= maxToolIterations && finalResponse.isEmpty()) {
            var lastResponse = getLlm().invokeWithTools(messages, List.of(), "none");
            finalResponse = lastResponse.getContent() != null ? lastResponse.getContent() : "";
        }

        // 保存到历史记录
        addMessage(sessionId, Message.userMessage(inputText));
        addMessage(sessionId, Message.assistantMessage(finalResponse));
        System.out.println("✅ " + getName() + " 响应完成");

        return finalResponse;
    }

    /**
     * 解析文本中的 {@code [TOOL_CALL:tool_name:parameters]} 标记。
     */
    private List<Map<String, String>> parseToolCalls(String text) {
        Pattern pattern = Pattern.compile("\\[TOOL_CALL:([^:]+):([^\\]]+)\\]");
        Matcher matcher = pattern.matcher(text);

        List<Map<String, String>> toolCalls = new ArrayList<>();
        while (matcher.find()) {
            Map<String, String> call = new LinkedHashMap<>();
            call.put("tool_name", matcher.group(1).trim());
            call.put("parameters", matcher.group(2).trim());
            call.put("original", matcher.group(0));
            toolCalls.add(call);
        }

        return toolCalls;
    }

    /**
     * 执行单个工具调用。
     */
    private String executeToolCall(String toolName, String parameters) {
        if (toolRegistry == null) {
            return "❌ 错误:未配置工具注册表";
        }

        try {
            com.helloagents.tools.ToolResponse result;

            // 智能参数解析
            if ("calculator".equals(toolName)) {
                // 计算器工具直接传入表达式字符串
                result = toolRegistry.executeTool(toolName, parameters);
            } else {
                // 其他工具使用智能参数解析
                Map<String, Object> paramDict = parseToolParameters(toolName, parameters);
                Tool tool = toolRegistry.getTool(toolName);
                if (tool == null) {
                    return "❌ 错误:未找到工具 '" + toolName + "'";
                }
                result = tool.run(paramDict);
            }

            return "🔧 工具 " + toolName + " 执行结果:\n" + result.getText();

        } catch (Exception e) {
            return "❌ 工具调用失败:" + e.getMessage();
        }
    }

    /**
     * 智能解析工具参数 — 支持 {@code key=value}、{@code key=value,key2=value2} 和直接参数三种格式。
     */
    private Map<String, Object> parseToolParameters(String toolName, String parameters) {
        Map<String, Object> paramDict = new LinkedHashMap<>();

        if (parameters.contains("=")) {
            if (parameters.contains(",")) {
                // 多个参数: action=search,query=Python,limit=3
                String[] pairs = parameters.split(",");
                for (String pair : pairs) {
                    if (pair.contains("=")) {
                        String[] keyValue = pair.split("=", 2);
                        paramDict.put(keyValue[0].trim(), keyValue[1].trim());
                    }
                }
            } else {
                // 单个参数: key=value
                String[] keyValue = parameters.split("=", 2);
                paramDict.put(keyValue[0].trim(), keyValue[1].trim());
            }
        } else {
            // 直接传入参数，根据工具类型智能推断
            if ("search".equals(toolName)) {
                paramDict.put("query", parameters);
            } else if ("memory".equals(toolName)) {
                paramDict.put("action", "search");
                paramDict.put("query", parameters);
            } else {
                paramDict.put("input", parameters);
            }
        }

        return paramDict;
    }

    // ==================== 流式响应 ====================

    /**
     * 流式运行方法 — 逐块返回 LLM 响应，同时实时打印。
     */
    public Iterator<String> streamRun(String sessionId, String inputText) {
        System.out.println("🌊 " + getName() + " 开始流式处理: " + inputText);

        List<Map<String, Object>> messages = new ArrayList<>();

        if (getSystemPrompt() != null && !getSystemPrompt().isBlank()) {
            messages.add(Map.of("role", "system", "content", getEnhancedSystemPrompt()));
        }

        List<Message> history = getHistory(sessionId);
        for (Message msg : history) {
            messages.add(msg.toDict());
        }
        messages.add(Map.of("role", "user", "content", inputText));

        // 流式调用 LLM
        StringBuilder fullResponse = new StringBuilder();
        System.out.print("📝 实时响应: ");

        Iterator<String> chunkIterator = getLlm().streamInvoke(messages);
        return new Iterator<>() {
            @Override
            public boolean hasNext() {
                return chunkIterator.hasNext();
            }

            @Override
            public String next() {
                String chunk = chunkIterator.next();
                fullResponse.append(chunk);
                System.out.print(chunk);
                System.out.flush();
                return chunk;
            }
        };
    }

    // ==================== 工具管理便利方法 ====================

    /**
     * 添加工具到 Agent。
     */
    public void addTool(Tool tool) {
        if (toolRegistry == null) {
            toolRegistry = new ToolRegistry();
            enableToolCalling = true;
        }
        toolRegistry.registerTool(tool);
        System.out.println("🔧 工具 '" + tool.getName() + "' 已添加");
    }

    /**
     * 检查是否有可用工具。
     */
    public boolean hasTools() {
        return enableToolCalling && toolRegistry != null;
    }

    /**
     * 移除指定工具。
     *
     * @param toolName 工具名称
     * @return 移除成功返回 {@code true}
     */
    public boolean removeTool(String toolName) {
        if (toolRegistry != null) {
            toolRegistry.unregister(toolName);
            return true;
        }
        return false;
    }

    /**
     * 列出所有已注册的工具名称。
     */
    public List<String> listTools() {
        if (toolRegistry != null) {
            return toolRegistry.listTools();
        }
        return new ArrayList<>();
    }
}
