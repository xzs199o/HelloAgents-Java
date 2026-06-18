package com.helloagents.tools.builtin.rag;

import com.helloagents.core.llm.HelloAgentsLLM;
import com.helloagents.core.llm.LLMResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * 查询扩展引擎 — 多查询扩展 (MQE) + 假设文档嵌入 (HyDE)。
 * <p>
 * 对应 Python: {@code _prompt_mqe()} + {@code _prompt_hyde()}
 * <p>
 * <b>MQE（多查询扩展）</b>：生成语义等价的多样化查询，提高检索召回率。
 * <b>HyDE（假设文档嵌入）</b>：先生成假设答案，再用答案检索，缩小语义鸿沟。
 */
public class QueryExpander {

    private static final Logger log = LoggerFactory.getLogger(QueryExpander.class);

    private final HelloAgentsLLM llm;

    public QueryExpander() {
        this(null);
    }

    public QueryExpander(HelloAgentsLLM llm) {
        this.llm = llm != null ? llm : createDefaultLlm();
    }

    /**
     * MQE 多查询扩展 — 生成语义等价的多样化查询。
     */
    public List<String> expandMqe(String query, int n) {
        if (query == null || query.isBlank()) return List.of();
        if (n <= 0) return List.of(query);

        try {
            List<Map<String, Object>> messages = new ArrayList<>();
            messages.add(Map.of("role", "system", "content",
                    "你是检索查询扩展助手。生成语义等价或互补的多样化查询。使用中文，简短，避免标点。"));
            messages.add(Map.of("role", "user", "content",
                    "原始查询：" + query + "\n请给出" + n + "个不同表述的查询，每行一个。"));

            LLMResponse response = llm.invoke(messages);
            String text = response.getContent();

            if (text == null || text.isBlank()) return List.of(query);

            List<String> expansions = new ArrayList<>();
            expansions.add(query);
            for (String line : text.split("\n")) {
                String cleaned = line.strip()
                        .replaceAll("^[\\d一二三四五六七八九十]+[.、)\\s]+", "")
                        .replaceAll("^[-*•]\\s*", "")
                        .replaceAll("^[\"']|[\"']$", "")
                        .strip();
                if (!cleaned.isEmpty() && !expansions.contains(cleaned)) {
                    expansions.add(cleaned);
                }
            }
            List<String> result = expansions.subList(0, Math.min(expansions.size(), n + 1));
            log.info("[RAG] MQE 扩展: '{}' → {} 个查询", query, result.size());
            return result;
        } catch (Exception e) {
            log.warn("[RAG] MQE 扩展失败: {}", e.getMessage());
            return List.of(query);
        }
    }

    /**
     * HyDE 假设文档嵌入 — 生成假设性答案段落用于检索。
     */
    public String expandHyde(String query) {
        if (query == null || query.isBlank()) return null;
        try {
            List<Map<String, Object>> messages = new ArrayList<>();
            messages.add(Map.of("role", "system", "content",
                    "根据用户问题，先写一段可能的答案性段落，用于向量检索的查询文档（不要分析过程）。"));
            messages.add(Map.of("role", "user", "content",
                    "问题：" + query + "\n请直接写一段中等长度、客观、包含关键术语的段落。"));
            LLMResponse response = llm.invoke(messages);
            String text = response.getContent();
            if (text == null || text.isBlank()) return null;
            log.info("[RAG] HyDE 扩展: '{}' → 生成 {} chars", query, text.length());
            return text.strip();
        } catch (Exception e) {
            log.warn("[RAG] HyDE 扩展失败: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 统一扩展 — 将 MQE + HyDE 整合为查询列表。
     */
    public List<String> buildExpandedQueries(String query, int topK,
                                              boolean enableMqe, int mqeExpansions,
                                              boolean enableHyde) {
        if (query == null || query.isBlank()) return List.of();
        List<String> expansions = new ArrayList<>();
        expansions.add(query);
        if (enableMqe && mqeExpansions > 0) {
            expansions.addAll(expandMqe(query, mqeExpansions));
        }
        if (enableHyde) {
            String hydeText = expandHyde(query);
            if (hydeText != null) expansions.add(hydeText);
        }
        List<String> unique = new ArrayList<>();
        for (String e : expansions) {
            if (e != null && !e.isBlank() && !unique.contains(e)) unique.add(e);
        }
        int maxExpansions = Math.max(1, Math.min(unique.size(), 1 + mqeExpansions + (enableHyde ? 1 : 0)));
        List<String> result = unique.subList(0, Math.min(unique.size(), maxExpansions));
        log.info("[RAG] 查询扩展完成: {} → {} 个查询变体", query, result.size());
        return result;
    }

    public boolean isLlmAvailable() { return llm != null; }

    private HelloAgentsLLM createDefaultLlm() {
        try {
            return HelloAgentsLLM.fromEnv();
        } catch (Exception e) {
            log.warn("[RAG] 无法创建默认 LLM: {}", e.getMessage());
            return null;
        }
    }
}
