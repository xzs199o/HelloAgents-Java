package com.helloagents.context;

import com.helloagents.core.message.Message;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 内存版历史存储 — 基于 ConcurrentHashMap。
 * <p>
 * 默认实现，适合单机部署。生产环境可替换为 RedisHistoryStore 等。
 */
public class InMemoryHistoryStore implements HistoryStore {

    private static final Logger log = LoggerFactory.getLogger(InMemoryHistoryStore.class);

    private final Map<String, List<Message>> store = new ConcurrentHashMap<>();

    @Override
    public List<Message> load(String sessionId) {
        List<Message> messages = store.get(sessionId);
        if (messages == null) {
            return List.of();
        }
        return new ArrayList<>(messages);
    }

    @Override
    public void append(String sessionId, Message message) {
        store.computeIfAbsent(sessionId, k -> {
            log.debug("📝 创建新会话历史: sessionId={}", sessionId);
            return new ArrayList<>();
        }).add(message);
    }

    @Override
    public void clear(String sessionId) {
        store.remove(sessionId);
        log.debug("🗑️ 清除会话历史: sessionId={}", sessionId);
    }

    /**
     * 获取当前存储的会话数。
     */
    public int sessionCount() {
        return store.size();
    }
}
