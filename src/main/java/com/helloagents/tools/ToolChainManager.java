package com.helloagents.tools;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 工具链管理器 — 管理多个工具链的注册、查询和执行。
 * <p>
 * 与 {@link ToolRegistry} 配合使用，将注册表中已注册的工具编排为可复用的流程。
 *
 * <pre>{@code
 * ToolRegistry registry = new ToolRegistry();
 * registry.registerTool(new SearchTool());
 * registry.registerTool(new CalculatorTool());
 *
 * ToolChainManager manager = new ToolChainManager(registry);
 *
 * // 注册工具链
 * ToolChain chain = new ToolChain("research", "搜索并分析");
 * chain.addStep("search", "{input}", "search_result");
 * manager.registerChain(chain);
 *
 * // 执行
 * String result = manager.executeChain("research", "量子计算最新进展");
 * }</pre>
 */
public class ToolChainManager {

    private static final Logger log = LoggerFactory.getLogger(ToolChainManager.class);

    private final ToolRegistry registry;
    private final Map<String, ToolChain> chains = new ConcurrentHashMap<>();

    public ToolChainManager(ToolRegistry registry) {
        this.registry = registry;
    }

    /**
     * 注册工具链。
     *
     * @param chain 工具链实例
     */
    public void registerChain(ToolChain chain) {
        chains.put(chain.getName(), chain);
        log.info("✅ 工具链 '{}' 已注册 ({} 个步骤)", chain.getName(), chain.getStepCount());
    }

    /**
     * 注销工具链。
     *
     * @param chainName 工具链名称
     */
    public void unregisterChain(String chainName) {
        if (chains.remove(chainName) != null) {
            log.info("🗑️ 工具链 '{}' 已注销", chainName);
        } else {
            log.warn("⚠️ 工具链 '{}' 不存在", chainName);
        }
    }

    /**
     * 执行指定的工具链。
     *
     * @param chainName  工具链名称
     * @param inputText  初始输入
     * @param context    初始上下文（可为 null）
     * @return 最后一个步骤的执行结果
     */
    public String executeChain(String chainName, String inputText, Map<String, Object> context) {
        ToolChain chain = chains.get(chainName);
        if (chain == null) {
            String msg = "工具链 '" + chainName + "' 不存在。可用链: " + listChainNames();
            log.error("❌ {}", msg);
            return "❌ " + msg;
        }
        return chain.execute(registry, inputText, context);
    }

    /**
     * 执行指定的工具链（无初始上下文）。
     */
    public String executeChain(String chainName, String inputText) {
        return executeChain(chainName, inputText, null);
    }

    /**
     * 获取工具链。
     */
    public ToolChain getChain(String chainName) {
        return chains.get(chainName);
    }

    /**
     * 列出所有工具链名称。
     */
    public List<String> listChainNames() {
        return new ArrayList<>(chains.keySet());
    }

    /**
     * 列出所有工具链信息。
     */
    public List<Map<String, Object>> listChains() {
        List<Map<String, Object>> result = new ArrayList<>();
        for (ToolChain chain : chains.values()) {
            result.add(Map.of(
                    "name", chain.getName(),
                    "description", chain.getDescription(),
                    "steps", chain.getStepCount()
            ));
        }
        return result;
    }

    /**
     * 清空所有工具链。
     */
    public void clear() {
        chains.clear();
        log.info("🧹 所有工具链已清空");
    }
}
