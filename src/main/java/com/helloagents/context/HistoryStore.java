package com.helloagents.context;

import com.helloagents.core.message.Message;

import java.util.List;

/**
 * 历史存储接口 — 按 userId 存储消息历史。
 * <p>
 * 将历史管理与 Agent 实例解耦，使得 Agent 可以是无状态单例，
 * 历史根据用户 ID 从外部存储加载/保存。
 * <p>
 * 实现可以是内存 Map、Redis、数据库等。
 */
public interface HistoryStore {

    /**
     * 加载指定用户的消息历史。
     *
     * @param userId 用户标识
     * @return 历史消息列表（副本，修改不影响存储）
     */
    List<Message> load(String sessionId);

    /**
     * 追加一条消息到指定会话的历史。
     *
     * @param sessionId 会话标识
     * @param message   消息
     */
    void append(String sessionId, Message message);

    /**
     * 清空指定会话的历史。
     *
     * @param sessionId 会话标识
     */
    void clear(String sessionId);
}
