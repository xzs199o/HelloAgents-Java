package com.helloagents.context;

import com.helloagents.core.message.Message;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Token 计数器 — 估算消息和文本的 token 数量。
 * <p>
 * 对应 Python: {@code hello_agents/context/token_counter.py TokenCounter}
 * <p>
 * 使用字符级估算（约 4 字符 ≈ 1 token），后续可接入 tiktoken 等精确计数。
 */
public class TokenCounter {

    /** 估算比例：平均每 token 约 4 个字符 */
    private static final double CHARS_PER_TOKEN = 4.0;

    /** 缓存已计数的消息 */
    private final Map<Integer, Integer> cache = new ConcurrentHashMap<>();
    private final String model;

    public TokenCounter() {
        this("deepseek-chat");
    }

    public TokenCounter(String model) {
        this.model = model;
    }

    /**
     * 估算单条消息的 token 数。
     * <p>
     * 对应 Python: {@code count_message(message)}
     */
    public int countMessage(Message message) {
        int hashCode = message.hashCode();
        return cache.computeIfAbsent(hashCode, k -> {
            String text = message.getContent();
            int tokens = estimateTokenCount(text);
            // 角色和格式开销
            tokens += 4; // ~4 tokens for role formatting
            return tokens;
        });
    }

    /**
     * 估算消息列表的总 token 数。
     * <p>
     * 对应 Python: {@code count_messages(messages)}
     */
    public int countMessages(List<Message> messages) {
        int total = 0;
        for (Message msg : messages) {
            total += countMessage(msg);
        }
        // 加上系统消息的固定开销
        total += 3; // ~3 tokens for system priming
        return total;
    }

    /**
     * 估算文本的 token 数。
     * <p>
     * 对应 Python: {@code count_text(text)}
     */
    public int countText(String text) {
        if (text == null || text.isEmpty()) return 0;
        return estimateTokenCount(text);
    }

    /**
     * 字符级 token 估算。
     * <p>
     * 英文约 4 字符/token，中文约 1.5-2 字符/token。
     * 这里使用加权平均：4 字符/token 作为通用估算。
     */
    private int estimateTokenCount(String text) {
        if (text == null || text.isEmpty()) return 0;

        int charCount = text.length();
        // 中文字符（CJK）计数
        int cjkCount = 0;
        for (char c : text.toCharArray()) {
            if (Character.isIdeographic(c) || (c >= 0x4E00 && c <= 0x9FFF)
                    || (c >= 0x3400 && c <= 0x4DBF)) {
                cjkCount++;
            }
        }

        int nonCjkCount = charCount - cjkCount;
        // 中文约 1.8 字符/token，英文约 4 字符/token
        double estimated = (cjkCount / 1.8) + (nonCjkCount / CHARS_PER_TOKEN);

        return Math.max(1, (int) Math.ceil(estimated));
    }

    /**
     * 清空缓存。
     */
    public void clearCache() {
        cache.clear();
    }

    /**
     * 获取缓存统计。
     */
    public Map<String, Object> getCacheStats() {
        Map<String, Object> stats = new HashMap<>();
        stats.put("cached_messages", cache.size());
        stats.put("total_cached_tokens", cache.values().stream().mapToInt(Integer::intValue).sum());
        return stats;
    }

    public String getModel() { return model; }
}
