package com.helloagents.core.llm.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.helloagents.core.exceptions.LLMException;
import com.helloagents.core.llm.LLMResponse;
import com.helloagents.core.llm.LLMToolResponse;
import com.helloagents.core.llm.ToolCall;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * OpenAI 兼容接口适配器（默认）。
 * <p>
 * 对应 Python: {@code hello_agents/core/llm_adapters.py OpenAIAdapter}
 * <p>
 * 支持：
 * <ul>
 *   <li>OpenAI 官方 API</li>
 *   <li>所有 OpenAI 兼容接口（DeepSeek、Qwen、Kimi、智谱等）</li>
 *   <li>Thinking Models（o1、deepseek-reasoner 等）</li>
 *   <li>流式和非流式调用</li>
 *   <li>Function Calling（工具调用）</li>
 * </ul>
 */
public class OpenAIAdapter extends BaseLLMAdapter {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    public OpenAIAdapter(String apiKey, String baseUrl, int timeout, String model) {
        super(apiKey, baseUrl, timeout, model);
    }

    @Override
    public LLMResponse invoke(List<Map<String, Object>> messages, Map<String, Object> kwargs) {
        long startTime = System.currentTimeMillis();

        try {
            String url = normalizeBaseUrl() + "/chat/completions";
            String requestBody = buildChatRequest(messages, false, kwargs);

            String responseBody = doHttpPost(url, requestBody);
            JsonNode root = OBJECT_MAPPER.readTree(responseBody);

            // 提取内容
            JsonNode choice = root.get("choices").get(0);
            JsonNode message = choice.get("message");
            String content = message.has("content") && !message.get("content").isNull()
                    ? message.get("content").asText() : "";

            // 提取 reasoning_content（thinking model）
            String reasoningContent = null;
            if (isThinkingModel(model) && message.has("reasoning_content")
                    && !message.get("reasoning_content").isNull()) {
                reasoningContent = message.get("reasoning_content").asText();
            }

            // 提取 usage
            Map<String, Integer> usage = extractUsage(root);

            long latencyMs = System.currentTimeMillis() - startTime;

            return new LLMResponse(content, model, usage, latencyMs, reasoningContent);

        } catch (Exception e) {
            throw new LLMException("OpenAI API 调用失败: " + e.getMessage(), e);
        }
    }

    @Override
    public Iterator<String> streamInvoke(List<Map<String, Object>> messages, Map<String, Object> kwargs) {
        long startTime = System.currentTimeMillis();

        try {
            String url = normalizeBaseUrl() + "/chat/completions";
            String requestBody = buildChatRequest(messages, true, kwargs);
            HttpURLConnection conn = createConnection(url, requestBody);
            conn.setRequestProperty("Accept", "text/event-stream");

            // 写入请求体
            try (OutputStream os = conn.getOutputStream()) {
                os.write(requestBody.getBytes(StandardCharsets.UTF_8));
                os.flush();
            }

            int responseCode = conn.getResponseCode();
            if (responseCode >= 400) {
                String errorBody = new String(conn.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
                throw new IOException("HTTP " + responseCode + " - " + errorBody);
            }

            BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));

            return new Iterator<>() {
                private String cachedLine = null;
                private boolean finished = false;
                private final StringBuilder collectedContent = new StringBuilder();

                @Override
                public boolean hasNext() {
                    if (finished) return false;
                    if (cachedLine != null) return true;
                    try {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            if (line.startsWith("data: ")) {
                                String data = line.substring(6);
                                if ("[DONE]".equals(data)) {
                                    finished = true;
                                    reader.close();
                                    return false;
                                }
                                try {
                                    JsonNode chunk = OBJECT_MAPPER.readTree(data);
                                    JsonNode choices = chunk.get("choices");
                                    if (choices != null && choices.size() > 0) {
                                        JsonNode delta = choices.get(0).get("delta");
                                        if (delta != null && delta.has("content")
                                                && !delta.get("content").isNull()) {
                                            cachedLine = delta.get("content").asText();
                                            collectedContent.append(cachedLine);
                                            return true;
                                        }
                                    }
                                } catch (Exception e) {
                                    // 跳过解析失败的 chunk
                                }
                            }
                        }
                        finished = true;
                        reader.close();
                        return false;
                    } catch (IOException e) {
                        finished = true;
                        return false;
                    }
                }

                @Override
                public String next() {
                    if (!hasNext()) throw new NoSuchElementException();
                    String result = cachedLine;
                    cachedLine = null;
                    return result;
                }
            };

        } catch (Exception e) {
            throw new LLMException("OpenAI API 流式调用失败: " + e.getMessage(), e);
        }
    }

    @Override
    public LLMToolResponse invokeWithTools(
            List<Map<String, Object>> messages,
            List<Map<String, Object>> tools,
            Object toolChoice,
            Map<String, Object> kwargs) {

        long startTime = System.currentTimeMillis();

        try {
            String url = normalizeBaseUrl() + "/chat/completions";
            String requestBody = buildToolRequest(messages, tools, toolChoice, kwargs);

            String responseBody = doHttpPost(url, requestBody);
            JsonNode root = OBJECT_MAPPER.readTree(responseBody);

            JsonNode choice = root.get("choices").get(0);
            JsonNode message = choice.get("message");

            // 提取文本内容
            String content = message.has("content") && !message.get("content").isNull()
                    ? message.get("content").asText() : null;

            // 提取工具调用
            List<ToolCall> toolCalls = new ArrayList<>();
            if (message.has("tool_calls") && !message.get("tool_calls").isNull()) {
                for (JsonNode tc : message.get("tool_calls")) {
                    toolCalls.add(new ToolCall(
                            tc.get("id").asText(),
                            tc.get("function").get("name").asText(),
                            tc.get("function").get("arguments").asText()
                    ));
                }
            }

            // 提取 usage
            Map<String, Integer> usage = extractUsage(root);

            long latencyMs = System.currentTimeMillis() - startTime;

            return new LLMToolResponse(content, toolCalls,
                    root.has("model") ? root.get("model").asText() : model,
                    usage, latencyMs);

        } catch (Exception e) {
            throw new LLMException("OpenAI Function Calling 调用失败: " + e.getMessage(), e);
        }
    }

    // ==================== 私有方法 ====================

    private String normalizeBaseUrl() {
        String url = baseUrl;
        if (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        // 移除 /chat/completions 后缀（如果已经包含）
        if (url.endsWith("/chat/completions")) {
            url = url.substring(0, url.length() - "/chat/completions".length());
        }
        return url;
    }

    private String buildChatRequest(List<Map<String, Object>> messages, boolean stream, Map<String, Object> kwargs) throws Exception {
        ObjectNode body = OBJECT_MAPPER.createObjectNode();
        body.put("model", model);
        body.put("stream", stream);

        // 构建消息数组
        ArrayNode msgArray = body.putArray("messages");
        for (Map<String, Object> msg : messages) {
            ObjectNode msgNode = msgArray.addObject();
            msgNode.put("role", (String) msg.get("role"));
            Object content = msg.get("content");
            if (content != null) {
                msgNode.put("content", content.toString());
            } else {
                msgNode.put("content", "");
            }
            // tool_calls (for assistant messages)
            if (msg.containsKey("tool_calls") && msg.get("tool_calls") != null) {
                msgNode.set("tool_calls", OBJECT_MAPPER.valueToTree(msg.get("tool_calls")));
            }
            // tool_call_id (for tool messages)
            if (msg.containsKey("tool_call_id") && msg.get("tool_call_id") != null) {
                msgNode.put("tool_call_id", (String) msg.get("tool_call_id"));
            }
        }

        // 额外参数
        if (kwargs != null) {
            if (kwargs.containsKey("temperature")) {
                body.put("temperature", ((Number) kwargs.get("temperature")).doubleValue());
            }
            if (kwargs.containsKey("max_tokens") && kwargs.get("max_tokens") != null) {
                body.put("max_tokens", ((Number) kwargs.get("max_tokens")).intValue());
            }
        }

        return OBJECT_MAPPER.writeValueAsString(body);
    }

    private String buildToolRequest(
            List<Map<String, Object>> messages,
            List<Map<String, Object>> tools,
            Object toolChoice,
            Map<String, Object> kwargs) throws Exception {

        ObjectNode body = OBJECT_MAPPER.createObjectNode();
        body.put("model", model);
        body.put("stream", false);

        // 构建消息数组
        ArrayNode msgArray = body.putArray("messages");
        for (Map<String, Object> msg : messages) {
            ObjectNode msgNode = OBJECT_MAPPER.createObjectNode();
            msgNode.put("role", (String) msg.get("role"));

            Object content = msg.get("content");
            if (content != null) {
                msgNode.put("content", content instanceof String ? (String) content : OBJECT_MAPPER.writeValueAsString(content));
            } else {
                msgNode.put("content", "");
            }

            // tool_calls
            if (msg.containsKey("tool_calls") && msg.get("tool_calls") != null) {
                msgNode.set("tool_calls", OBJECT_MAPPER.valueToTree(msg.get("tool_calls")));
            }
            // tool_call_id
            if (msg.containsKey("tool_call_id") && msg.get("tool_call_id") != null) {
                msgNode.put("tool_call_id", (String) msg.get("tool_call_id"));
            }

            msgArray.add(msgNode);
        }

        // 工具 schemas
        if (tools != null && !tools.isEmpty()) {
            body.set("tools", OBJECT_MAPPER.valueToTree(tools));
        }

        // tool_choice
        if (toolChoice != null) {
            body.set("tool_choice", OBJECT_MAPPER.valueToTree(toolChoice));
        }

        // 额外参数
        if (kwargs != null) {
            if (kwargs.containsKey("temperature")) {
                body.put("temperature", ((Number) kwargs.get("temperature")).doubleValue());
            }
            if (kwargs.containsKey("max_tokens") && kwargs.get("max_tokens") != null) {
                body.put("max_tokens", ((Number) kwargs.get("max_tokens")).intValue());
            }
        }

        return OBJECT_MAPPER.writeValueAsString(body);
    }

    private String doHttpPost(String urlStr, String requestBody) throws IOException {
        HttpURLConnection conn = createConnection(urlStr, requestBody);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Authorization", "Bearer " + apiKey);

        try (OutputStream os = conn.getOutputStream()) {
            os.write(requestBody.getBytes(StandardCharsets.UTF_8));
            os.flush();
        }

        int responseCode = conn.getResponseCode();
        if (responseCode != 200) {
            String errorBody;
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(
                            responseCode >= 400 ? conn.getErrorStream() : conn.getInputStream(),
                            StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line);
                }
                errorBody = sb.toString();
            }
            throw new IOException("HTTP " + responseCode + ": " + errorBody);
        }

        StringBuilder response = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                response.append(line);
            }
        }
        return response.toString();
    }

    private HttpURLConnection createConnection(String urlStr, String requestBody) throws IOException {
        URL url = URI.create(urlStr).toURL();
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setConnectTimeout(timeout * 1000);
        conn.setReadTimeout(timeout * 1000);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Authorization", "Bearer " + apiKey);
        return conn;
    }

    private Map<String, Integer> extractUsage(JsonNode root) {
        Map<String, Integer> usage = new LinkedHashMap<>();
        if (root.has("usage") && !root.get("usage").isNull()) {
            JsonNode u = root.get("usage");
            if (u.has("prompt_tokens")) usage.put("prompt_tokens", u.get("prompt_tokens").asInt());
            if (u.has("completion_tokens")) usage.put("completion_tokens", u.get("completion_tokens").asInt());
            if (u.has("total_tokens")) usage.put("total_tokens", u.get("total_tokens").asInt());
        }
        return usage;
    }
}
