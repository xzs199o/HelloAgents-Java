package com.helloagents.tools;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.*;

/**
 * 异步工具执行器 — 支持工具的异步执行和并行批量调用。
 * <p>
 * 基于 {@link CompletableFuture} 和线程池实现，适用于耗时工具（网络请求、文件IO等）的非阻塞执行。
 * <p>
 * 使用模式：
 * <ul>
 *   <li><b>单个异步</b> — {@link #executeAsync(String, String)} 提交一个工具任务</li>
 *   <li><b>并行批量</b> — {@link #executeParallel(List)} 同时执行多个独立工具</li>
 *   <li><b>超时控制</b> — {@link #executeAsync(String, String, long, TimeUnit)} 设置超时</li>
 * </ul>
 *
 * <pre>{@code
 * AsyncToolExecutor executor = new AsyncToolExecutor(registry, 4);
 *
 * // 并行搜索多个关键词
 * List<AsyncToolExecutor.ToolTask> tasks = List.of(
 *     new AsyncToolExecutor.ToolTask("search", "Java 21"),
 *     new AsyncToolExecutor.ToolTask("search", "Spring Boot 3.4"),
 *     new AsyncToolExecutor.ToolTask("search", "Virtual Threads")
 * );
 * List<String> results = executor.executeParallel(tasks);
 *
 * executor.shutdown();
 * }</pre>
 */
public class AsyncToolExecutor implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(AsyncToolExecutor.class);

    private final ToolRegistry registry;
    private final ExecutorService executor;

    /**
     * @param registry   工具注册表
     * @param maxWorkers 线程池大小
     */
    public AsyncToolExecutor(ToolRegistry registry, int maxWorkers) {
        this.registry = registry;
        this.executor = Executors.newFixedThreadPool(maxWorkers, r -> {
            Thread t = new Thread(r, "async-tool-");
            t.setDaemon(true);
            return t;
        });
        log.info("🚀 AsyncToolExecutor 已创建，线程池大小: {}", maxWorkers);
    }

    /**
     * 默认线程池大小（CPU 核心数）。
     */
    public AsyncToolExecutor(ToolRegistry registry) {
        this(registry, Runtime.getRuntime().availableProcessors());
    }

    // ==================== 单个异步执行 ====================

    /**
     * 异步执行单个工具，返回 {@link CompletableFuture}。
     *
     * @param toolName  工具名称
     * @param inputText 输入参数（JSON 字符串或普通文本）
     * @return 异步结果 Future
     */
    public CompletableFuture<String> executeAsync(String toolName, String inputText) {
        log.info("📤 提交异步任务: {} ('{}')", toolName,
                inputText.length() > 40 ? inputText.substring(0, 40) + "..." : inputText);

        return CompletableFuture.supplyAsync(() -> {
            long start = System.currentTimeMillis();
            try {
                ToolResponse response = registry.executeTool(toolName, inputText);
                long elapsed = System.currentTimeMillis() - start;

                if (response.isError()) {
                    log.warn("⚠️ 异步任务 {} 失败 ({}ms): {}", toolName, elapsed, response.getText());
                } else {
                    log.info("✅ 异步任务 {} 完成 ({}ms)", toolName, elapsed);
                }

                return response.getText();
            } catch (Exception e) {
                log.error("❌ 异步任务 {} 异常: {}", toolName, e.getMessage());
                return "错误: 执行工具 '" + toolName + "' 时发生异常: " + e.getMessage();
            }
        }, executor);
    }

    /**
     * 异步执行单个工具（带超时）。
     *
     * @param toolName  工具名称
     * @param inputText 输入参数
     * @param timeout   超时时间
     * @param unit      时间单位
     * @return 异步结果 Future（超时后抛出 TimeoutException）
     */
    public CompletableFuture<String> executeAsync(String toolName, String inputText,
                                                   long timeout, TimeUnit unit) {
        CompletableFuture<String> future = executeAsync(toolName, inputText);
        return future.orTimeout(timeout, unit)
                .exceptionally(ex -> {
                    if (ex instanceof TimeoutException) {
                        log.warn("⏰ 异步任务 {} 超时 ({} {})", toolName, timeout, unit);
                        return "错误: 工具 '" + toolName + "' 执行超时 (" + timeout + " " +
                                unit.toString().toLowerCase() + ")";
                    }
                    return "错误: " + ex.getMessage();
                });
    }

    // ==================== 并行执行 ====================

    /**
     * 并行执行多个工具任务，等待全部完成后返回结果列表。
     * <p>
     * 适用于多个独立查询场景，如同时搜索多个关键词。
     *
     * @param tasks 工具任务列表
     * @return 每个任务的执行结果（顺序与输入一致）
     */
    public List<String> executeParallel(List<ToolTask> tasks) {
        if (tasks == null || tasks.isEmpty()) {
            return List.of();
        }

        log.info("🚀 开始并行执行 {} 个工具任务", tasks.size());

        // 提交所有异步任务
        @SuppressWarnings("unchecked")
        CompletableFuture<String>[] futures = tasks.stream()
                .map(task -> executeAsync(task.toolName, task.inputText))
                .toArray(CompletableFuture[]::new);

        // 等待所有任务完成
        CompletableFuture.allOf(futures).join();

        // 收集结果
        List<String> results = new ArrayList<>();
        for (int i = 0; i < futures.length; i++) {
            try {
                results.add(futures[i].get());
            } catch (Exception e) {
                log.error("❌ 并行任务 {} 获取结果失败: {}", i + 1, e.getMessage());
                results.add("错误: " + e.getMessage());
            }
        }

        log.info("✅ 所有并行任务执行完成");
        return results;
    }

    /**
     * 并行执行多个工具任务（带超时）。
     *
     * @param tasks   工具任务列表
     * @param timeout 总超时时间
     * @param unit    时间单位
     * @return 每个任务的执行结果
     */
    public List<String> executeParallel(List<ToolTask> tasks, long timeout, TimeUnit unit) {
        if (tasks == null || tasks.isEmpty()) {
            return List.of();
        }

        log.info("🚀 开始并行执行 {} 个工具任务 (超时: {} {})", tasks.size(), timeout, unit);

        @SuppressWarnings("unchecked")
        CompletableFuture<String>[] futures = tasks.stream()
                .map(task -> executeAsync(task.toolName, task.inputText, timeout, unit))
                .toArray(CompletableFuture[]::new);

        try {
            CompletableFuture.allOf(futures).get(timeout, unit);
        } catch (TimeoutException e) {
            log.warn("⏰ 并行执行整体超时，返回已完成的结果");
        } catch (Exception e) {
            log.error("❌ 并行执行异常: {}", e.getMessage());
        }

        List<String> results = new ArrayList<>();
        for (int i = 0; i < futures.length; i++) {
            try {
                if (futures[i].isDone()) {
                    results.add(futures[i].get());
                } else {
                    results.add("错误: 任务 " + (i + 1) + " 未在超时时间内完成");
                }
            } catch (Exception e) {
                results.add("错误: " + e.getMessage());
            }
        }

        return results;
    }

    /**
     * 并行执行相同工具的多个输入。
     *
     * @param toolName 工具名称
     * @param inputs   多个输入参数
     * @return 每个输入的执行结果
     */
    public List<String> executeParallel(String toolName, List<String> inputs) {
        List<ToolTask> tasks = inputs.stream()
                .map(input -> new ToolTask(toolName, input))
                .toList();
        return executeParallel(tasks);
    }

    // ==================== 资源管理 ====================

    /**
     * 关闭线程池，等待当前任务完成。
     */
    @Override
    public void close() {
        shutdown();
    }

    /**
     * 优雅关闭：等待进行中的任务完成。
     */
    public void shutdown() {
        log.info("🔄 关闭 AsyncToolExecutor...");
        executor.shutdown();
        try {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
        log.info("✅ AsyncToolExecutor 已关闭");
    }

    /**
     * 立即关闭，取消进行中的任务。
     */
    public void shutdownNow() {
        executor.shutdownNow();
        log.info("⚡ AsyncToolExecutor 已强制关闭");
    }

    // ==================== 内部类 ====================

    /**
     * 工具任务定义 — 包装工具名称和输入参数。
     */
    public record ToolTask(String toolName, String inputText) {

        /**
         * 创建任务（便捷工厂方法）。
         */
        public static ToolTask of(String toolName, String inputText) {
            return new ToolTask(toolName, inputText);
        }
    }
}
