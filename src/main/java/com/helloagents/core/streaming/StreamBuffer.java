package com.helloagents.core.streaming;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

/**
 * 流式输出缓冲区 — 用于收集和管理流式事件。
 * <p>
 * 对应 Python: {@code hello_agents/core/streaming.py StreamBuffer}
 * <p>
 * 支持事件缓冲、背压控制、事件过滤。
 */
public class StreamBuffer {

    private final int maxBufferSize;
    private final LinkedList<StreamEvent> events;

    public StreamBuffer(int maxBufferSize) {
        this.maxBufferSize = maxBufferSize;
        this.events = new LinkedList<>();
    }

    public StreamBuffer() {
        this(100);
    }

    /**
     * 添加事件到缓冲区。
     */
    public void add(StreamEvent event) {
        events.add(event);
        // 背压控制：超过最大缓冲区大小时丢弃最旧的事件
        if (events.size() > maxBufferSize) {
            events.removeFirst();
        }
    }

    /**
     * 获取所有事件。
     */
    public List<StreamEvent> getAll() {
        return new ArrayList<>(events);
    }

    /**
     * 清空缓冲区。
     */
    public void clear() {
        events.clear();
    }

    /**
     * 缓冲区大小。
     */
    public int size() {
        return events.size();
    }
}
