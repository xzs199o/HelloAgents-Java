package com.helloagents.tools;

import lombok.Data;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 工具熔断器 — 防止工具连续失败导致的死循环。
 * <p>
 * 对应 Python: {@code hello_agents/tools/circuit_breaker.py CircuitBreaker}
 * <p>
 * 状态机：Closed (正常) → Open (熔断) → Closed (恢复)
 */
public class CircuitBreaker {

    private static final Logger log = LoggerFactory.getLogger(CircuitBreaker.class);

    private final int failureThreshold;
    private final long recoveryTimeoutMs;
    private final boolean enabled;

    /** 失败计数（每个工具） */
    private final Map<String, Integer> failureCounts = new ConcurrentHashMap<>();

    /** 熔断开启时间 */
    private final Map<String, Long> openTimestamps = new ConcurrentHashMap<>();

    public CircuitBreaker() {
        this(3, 300_000, true);
    }

    /**
     * @param failureThreshold  连续失败多少次后熔断
     * @param recoveryTimeoutMs 熔断后恢复时间（毫秒）
     * @param enabled           是否启用
     */
    public CircuitBreaker(int failureThreshold, long recoveryTimeoutMs, boolean enabled) {
        this.failureThreshold = failureThreshold;
        this.recoveryTimeoutMs = recoveryTimeoutMs;
        this.enabled = enabled;
    }

    /**
     * 检查工具是否被熔断。
     *
     * @param toolName 工具名称
     * @return true 表示工具被禁用
     */
    public boolean isOpen(String toolName) {
        if (!enabled) return false;

        Long openTime = openTimestamps.get(toolName);
        if (openTime == null) return false;

        // 检查是否可以自动恢复
        if (System.currentTimeMillis() - openTime > recoveryTimeoutMs) {
            close(toolName);
            return false;
        }

        return true;
    }

    /**
     * 记录工具执行结果。
     *
     * @param toolName 工具名称
     * @param response 工具响应
     */
    public void recordResult(String toolName, ToolResponse response) {
        if (!enabled) return;

        if (response.isError()) {
            onFailure(toolName);
        } else {
            onSuccess(toolName);
        }
    }

    private void onFailure(String toolName) {
        int count = failureCounts.merge(toolName, 1, Integer::sum);
        if (count >= failureThreshold) {
            openTimestamps.put(toolName, System.currentTimeMillis());
            log.warn("🔴 Circuit Breaker: 工具 '{}' 已熔断（连续 {} 次失败）", toolName, count);
        }
    }

    private void onSuccess(String toolName) {
        failureCounts.remove(toolName);
        openTimestamps.remove(toolName);
    }

    /**
     * 手动关闭熔断器（恢复工具）。
     */
    public void close(String toolName) {
        failureCounts.remove(toolName);
        openTimestamps.remove(toolName);
        log.info("🟢 Circuit Breaker: 工具 '{}' 已恢复", toolName);
    }

    /**
     * 重置所有熔断器。
     */
    public void resetAll() {
        failureCounts.clear();
        openTimestamps.clear();
        log.info("🔄 Circuit Breaker: 所有工具已重置");
    }

    /**
     * 获取工具状态。
     */
    public Map<String, Object> getStatus(String toolName) {
        Map<String, Object> status = new HashMap<>();
        status.put("is_open", isOpen(toolName));
        status.put("failure_count", failureCounts.getOrDefault(toolName, 0));
        Long openTime = openTimestamps.get(toolName);
        if (openTime != null) {
            long remaining = recoveryTimeoutMs - (System.currentTimeMillis() - openTime);
            status.put("recover_in_seconds", Math.max(0, remaining / 1000));
        }
        return status;
    }
}
