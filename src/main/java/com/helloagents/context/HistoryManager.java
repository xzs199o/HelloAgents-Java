package com.helloagents.context;

import com.helloagents.core.message.Message;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 历史消息管理器 — 只追加，不编辑。
 * <p>
 * 对应 Python: {@code hello_agents/context/history.py HistoryManager}
 * <p>
 * 特性：
 * <ul>
 *   <li>消息追加（只追加，不编辑，缓存友好）</li>
 *   <li>历史压缩（生成 summary + 保留最近轮次）</li>
 *   <li>会话序列化/反序列化</li>
 *   <li>轮次边界检测</li>
 * </ul>
 */
public class HistoryManager {

    private final List<Message> history = new ArrayList<>();
    private final int minRetainRounds;
    private final double compressionThreshold;

    public HistoryManager() {
        this(10, 0.8);
    }

    /**
     * @param minRetainRounds    压缩时保留的最小完整轮次数
     * @param compressionThreshold 压缩阈值
     */
    public HistoryManager(int minRetainRounds, double compressionThreshold) {
        this.minRetainRounds = minRetainRounds;
        this.compressionThreshold = compressionThreshold;
    }

    /**
     * 追加消息（只追加，不编辑）。
     */
    public void append(Message message) {
        history.add(message);
    }

    /**
     * 获取历史副本。
     */
    public List<Message> getHistory() {
        return new ArrayList<>(history);
    }

    /**
     * 清空历史。
     */
    public void clear() {
        history.clear();
    }

    /**
     * 预估完整轮次数。
     * <p>
     * 一轮定义：1 条 user 消息 + N 条 assistant/tool/summary 消息。
     */
    public int estimateRounds() {
        int rounds = 0;
        int i = 0;
        while (i < history.size()) {
            if ("user".equals(history.get(i).getRole())) {
                rounds++;
                i++;
                while (i < history.size() && !"user".equals(history.get(i).getRole())) {
                    i++;
                }
            } else {
                i++;
            }
        }
        return rounds;
    }

    /**
     * 查找每轮的起始索引。
     */
    public List<Integer> findRoundBoundaries() {
        List<Integer> boundaries = new ArrayList<>();
        for (int i = 0; i < history.size(); i++) {
            if ("user".equals(history.get(i).getRole())) {
                boundaries.add(i);
            }
        }
        return boundaries;
    }

    /**
     * 压缩历史。
     * <p>
     * 将旧历史替换为 summary 消息，保留最近 N 轮完整对话。
     *
     * @param summary 历史摘要文本
     */
    public void compress(String summary) {
        int rounds = estimateRounds();
        if (rounds <= minRetainRounds) {
            return;
        }

        List<Integer> boundaries = findRoundBoundaries();
        int keepFromIndex;
        if (boundaries.size() > minRetainRounds) {
            keepFromIndex = boundaries.get(boundaries.size() - minRetainRounds);
        } else {
            return;
        }

        // 生成 summary 消息
        Message summaryMsg = new Message(
                "## Archived Session Summary\n" + summary,
                "summary",
                Map.of("compressed_at", LocalDateTime.now().toString())
        );

        // 替换历史：summary + 保留的最近轮次
        List<Message> newHistory = new ArrayList<>();
        newHistory.add(summaryMsg);
        newHistory.addAll(history.subList(keepFromIndex, history.size()));

        history.clear();
        history.addAll(newHistory);
    }

    /**
     * 序列化为字典（用于会话保存）。
     */
    public Map<String, Object> toDict() {
        Map<String, Object> dict = new LinkedHashMap<>();
        List<Map<String, Object>> messages = new ArrayList<>();
        for (Message msg : history) {
            messages.add(msg.toDict());
        }
        dict.put("messages", messages);
        dict.put("min_retain_rounds", minRetainRounds);
        dict.put("compression_threshold", compressionThreshold);
        return dict;
    }

    /**
     * 从字典加载（用于会话恢复）。
     */
    @SuppressWarnings("unchecked")
    public void loadFromDict(Map<String, Object> data) {
        history.clear();
        List<Map<String, Object>> messages = (List<Map<String, Object>>) data.get("messages");
        if (messages != null) {
            for (Map<String, Object> msgData : messages) {
                Message msg = new Message(
                        (String) msgData.get("content"),
                        (String) msgData.get("role")
                );
                history.add(msg);
            }
        }
    }

    /**
     * 历史大小。
     */
    public int size() {
        return history.size();
    }
}
