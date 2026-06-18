package com.helloagents.tools.builtin;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helloagents.tools.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;

/**
 * 智能混合搜索工具 — 整合 Tavily 和 SerpApi 多个搜索源。
 * <p>
 * 支持三种后端模式：
 * <ul>
 *   <li><b>hybrid</b> — 智能选择，优先 Tavily（AI 优化搜索），失败时自动降级到 SerpApi</li>
 *   <li><b>tavily</b> — 仅使用 Tavily API</li>
 *   <li><b>serpapi</b> — 仅使用 SerpApi</li>
 * </ul>
 * <p>
 * API 密钥通过环境变量配置：
 * <ul>
 *   <li>{@code TAVILY_API_KEY} — Tavily API 密钥</li>
 *   <li>{@code SERPAPI_API_KEY} — SerpApi API 密钥</li>
 * </ul>
 */
public class SearchTool extends Tool {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private static final String TAVILY_URL = "https://api.tavily.com/search";
    private static final String SERPAPI_URL = "https://serpapi.com/search";

    private final String backend;
    private final String tavilyKey;
    private final String serpapiKey;
    private final List<String> availableBackends = new ArrayList<>();

    /**
     * 使用默认 hybrid 模式创建搜索工具。
     * API 密钥从环境变量 TAVILY_API_KEY / SERPAPI_API_KEY 读取。
     */
    public SearchTool() {
        this("hybrid", null, null);
    }

    /**
     * @param backend     后端模式: "hybrid" / "tavily" / "serpapi"
     * @param tavilyKey   Tavily API 密钥（null 则从环境变量读取）
     * @param serpapiKey  SerpApi API 密钥（null 则从环境变量读取）
     */
    public SearchTool(String backend, String tavilyKey, String serpapiKey) {
        super("search",
                "智能网页搜索引擎，支持混合搜索模式，自动选择最佳搜索源。"
                        + "用于搜索实时信息、新闻、事实数据等。",
                false);

        this.backend = backend != null ? backend.toLowerCase() : "hybrid";
        this.tavilyKey = tavilyKey != null ? tavilyKey : System.getenv("TAVILY_API_KEY");
        this.serpapiKey = serpapiKey != null ? serpapiKey : System.getenv("SERPAPI_API_KEY");

        detectAvailableBackends();
    }

    // ==================== 后端检测 ====================

    /**
     * 根据可用的 API 密钥检测可用的搜索后端。
     */
    private void detectAvailableBackends() {
        if (tavilyKey != null && !tavilyKey.isBlank()) {
            availableBackends.add("tavily");
        }
        if (serpapiKey != null && !serpapiKey.isBlank()) {
            availableBackends.add("serpapi");
        }

        if (availableBackends.isEmpty()) {
            System.out.println("⚠️ 没有可用的搜索源，请配置 TAVILY_API_KEY 或 SERPAPI_API_KEY 环境变量");
        } else {
            System.out.println("🔧 可用搜索源: " + String.join(", ", availableBackends));
        }
    }

    // ==================== 核心执行逻辑 ====================

    @Override
    public ToolResponse run(Map<String, Object> parameters) {
        String query = String.valueOf(parameters.getOrDefault("query",
                parameters.getOrDefault("input", "")));

        if (query == null || query.isBlank() || "null".equals(query)) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "搜索查询不能为空");
        }

        // 检查是否有可用的搜索源
        if (availableBackends.isEmpty()) {
            return ToolResponse.error(ToolErrorCode.API_ERROR,
                    "没有可用的搜索源。请配置环境变量 TAVILY_API_KEY 或 SERPAPI_API_KEY。\n"
                            + "获取地址: https://tavily.com/ 或 https://serpapi.com/");
        }

        System.out.println("🔍 开始搜索: " + query + " (模式: " + backend + ")");

        try {
            String result = executeSearch(query);
            return ToolResponse.success(result, Map.of(
                    "query", query,
                    "backend", backend,
                    "available_backends", availableBackends
            ));
        } catch (Exception e) {
            return ToolResponse.error(ToolErrorCode.EXECUTION_ERROR,
                    "搜索失败: " + e.getMessage(),
                    null,
                    Map.of("query", query, "backend", backend));
        }
    }

    /**
     * 根据配置的后端模式执行搜索。
     */
    private String executeSearch(String query) {
        return switch (backend) {
            case "tavily" -> searchTavily(query);
            case "serpapi" -> searchSerpApi(query);
            case "hybrid" -> searchHybrid(query);
            default -> "❌ 不支持的后端模式: " + backend + "，支持: hybrid, tavily, serpapi";
        };
    }

    // ==================== 混合搜索（智能降级） ====================

    /**
     * 混合搜索 — 优先使用 Tavily，失败时自动降级到 SerpApi。
     */
    private String searchHybrid(String query) {
        if (availableBackends.contains("tavily")) {
            try {
                return "📊 Tavily AI 搜索结果:\n\n" + searchTavily(query);
            } catch (Exception e) {
                System.out.println("⚠️ Tavily 搜索失败: " + e.getMessage());
                if (availableBackends.contains("serpapi")) {
                    System.out.println("🔄 切换到 SerpApi 搜索");
                    try {
                        return "🌐 SerpApi Google 搜索结果 (Tavily 不可用):\n\n" + searchSerpApi(query);
                    } catch (Exception e2) {
                        System.out.println("⚠️ SerpApi 搜索也失败: " + e2.getMessage());
                    }
                }
                return "❌ 所有搜索源都失败了";
            }
        } else if (availableBackends.contains("serpapi")) {
            try {
                return "🌐 SerpApi Google 搜索结果:\n\n" + searchSerpApi(query);
            } catch (Exception e) {
                System.out.println("⚠️ SerpApi 搜索失败: " + e.getMessage());
            }
        }

        return "❌ 没有可用的搜索源";
    }

    // ==================== Tavily 搜索 ====================

    /**
     * 调用 Tavily Search API。
     * <p>
     * API 文档: https://docs.tavily.com/api-reference/endpoint/search
     */
    private String searchTavily(String query) {
        if (tavilyKey == null || tavilyKey.isBlank()) {
            throw new RuntimeException("Tavily API 密钥未配置");
        }

        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("api_key", tavilyKey);
            body.put("query", query);
            body.put("search_depth", "basic");
            body.put("include_answer", true);
            body.put("max_results", 3);

            String json = OBJECT_MAPPER.writeValueAsString(body);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(TAVILY_URL))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .timeout(Duration.ofSeconds(30))
                    .build();

            HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                throw new RuntimeException("Tavily API 返回状态码: " + response.statusCode());
            }

            Map<String, Object> result = OBJECT_MAPPER.readValue(response.body(),
                    new TypeReference<Map<String, Object>>() {});

            return formatTavilyResult(result);

        } catch (java.io.IOException e) {
            throw new RuntimeException("Tavily API 网络请求失败: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Tavily API 请求被中断", e);
        }
    }

    @SuppressWarnings("unchecked")
    private String formatTavilyResult(Map<String, Object> response) {
        StringBuilder sb = new StringBuilder();

        // AI 直接答案
        Object answer = response.get("answer");
        if (answer != null && !answer.toString().isBlank()) {
            sb.append("💡 AI 直接答案: ").append(answer).append("\n\n");
        }

        // 搜索结果列表
        List<Map<String, Object>> results = (List<Map<String, Object>>) response.get("results");
        if (results != null && !results.isEmpty()) {
            sb.append("🔗 相关结果:\n");
            int count = 0;
            for (Map<String, Object> item : results) {
                count++;
                String title = String.valueOf(item.getOrDefault("title", "无标题"));
                String content = String.valueOf(item.getOrDefault("content", ""));
                String url = String.valueOf(item.getOrDefault("url", ""));

                // 截断内容
                if (content.length() > 200) {
                    content = content.substring(0, 200) + "...";
                }

                sb.append("[").append(count).append("] ").append(title).append("\n");
                sb.append("    ").append(content).append("\n");
                sb.append("    来源: ").append(url).append("\n\n");
            }
        } else {
            sb.append("未找到相关结果。\n");
        }

        return sb.toString();
    }

    // ==================== SerpApi 搜索 ====================

    /**
     * 调用 SerpApi Search API。
     * <p>
     * API 文档: https://serpapi.com/search-api
     */
    private String searchSerpApi(String query) {
        if (serpapiKey == null || serpapiKey.isBlank()) {
            throw new RuntimeException("SerpApi API 密钥未配置");
        }

        try {
            String url = SERPAPI_URL + "?q=" + urlEncode(query)
                    + "&api_key=" + urlEncode(serpapiKey)
                    + "&num=3&engine=google";

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .GET()
                    .timeout(Duration.ofSeconds(30))
                    .build();

            HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                throw new RuntimeException("SerpApi 返回状态码: " + response.statusCode());
            }

            Map<String, Object> result = OBJECT_MAPPER.readValue(response.body(),
                    new TypeReference<Map<String, Object>>() {});

            return formatSerpApiResult(result);

        } catch (java.io.IOException e) {
            throw new RuntimeException("SerpApi 网络请求失败: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("SerpApi 请求被中断", e);
        }
    }

    @SuppressWarnings("unchecked")
    private String formatSerpApiResult(Map<String, Object> response) {
        StringBuilder sb = new StringBuilder();

        // 知识图谱（如果有）
        Map<String, Object> knowledgeGraph = (Map<String, Object>) response.get("knowledge_graph");
        if (knowledgeGraph != null) {
            Object title = knowledgeGraph.get("title");
            Object desc = knowledgeGraph.get("description");
            if (title != null) {
                sb.append("📌 知识图谱: ").append(title).append("\n");
                if (desc != null) {
                    String descStr = desc.toString();
                    if (descStr.length() > 300) {
                        descStr = descStr.substring(0, 300) + "...";
                    }
                    sb.append("    ").append(descStr).append("\n");
                }
                sb.append("\n");
            }
        }

        // 有机搜索结果
        List<Map<String, Object>> organicResults = (List<Map<String, Object>>) response.get("organic_results");
        if (organicResults != null && !organicResults.isEmpty()) {
            sb.append("🔗 Google 搜索结果:\n");
            int count = 0;
            for (Map<String, Object> item : organicResults) {
                count++;
                String title = String.valueOf(item.getOrDefault("title", "无标题"));
                String snippet = String.valueOf(item.getOrDefault("snippet", ""));
                String link = String.valueOf(item.getOrDefault("link", ""));

                if (snippet.length() > 200) {
                    snippet = snippet.substring(0, 200) + "...";
                }

                sb.append("[").append(count).append("] ").append(title).append("\n");
                sb.append("    ").append(snippet).append("\n");
                sb.append("    来源: ").append(link).append("\n\n");
            }
        } else {
            sb.append("未找到搜索结果。\n");
        }

        return sb.toString();
    }

    // ==================== 工具参数 ====================

    @Override
    public List<ToolParameter> getParameters() {
        return List.of(
                new ToolParameter("query", "string", "搜索查询关键词", true),
                new ToolParameter("backend", "string", "搜索后端模式: hybrid(默认)/tavily/serpapi", false, "hybrid"),
                new ToolParameter("max_results", "number", "最大返回结果数(1-10)", false, 3)
        );
    }

    // ==================== 辅助方法 ====================

    /**
     * 手动 URL 编码（避免引入整个 URLEncoder 的复杂性）。
     */
    private static String urlEncode(String value) {
        StringBuilder sb = new StringBuilder();
        for (char c : value.toCharArray()) {
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9')
                    || c == '-' || c == '_' || c == '.' || c == '~') {
                sb.append(c);
            } else if (c == ' ') {
                sb.append("%20");
            } else {
                String hex = Integer.toHexString(c);
                if (hex.length() == 1) {
                    sb.append("%0").append(hex);
                } else if (hex.length() == 2) {
                    sb.append("%").append(hex);
                } else {
                    // 多字节字符使用 UTF-8 编码
                    try {
                        byte[] bytes = String.valueOf(c).getBytes("UTF-8");
                        for (byte b : bytes) {
                            sb.append("%").append(String.format("%02X", b & 0xFF));
                        }
                    } catch (Exception e) {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }

    // ==================== Getter ====================

    public String getBackend() { return backend; }
    public List<String> getAvailableBackends() { return Collections.unmodifiableList(availableBackends); }
}
