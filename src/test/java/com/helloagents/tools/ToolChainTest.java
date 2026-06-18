package com.helloagents.tools;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link ToolChain} 单元测试 — 演示工具链的编排与执行流程。
 * <p>
 * 核心概念展示：
 * <ol>
 *   <li><b>步骤编排</b>：多个工具按顺序串联</li>
 *   <li><b>变量传递</b>：上一步输出通过 {@code {key}} 注入下一步</li>
 *   <li><b>管理器集成</b>：ToolChainManager 统一注册和执行</li>
 *   <li><b>错误处理</b>：模板变量缺失时的容错</li>
 * </ol>
 */
class ToolChainTest {

    private ToolRegistry registry;
    private ToolChainManager manager;

    @BeforeEach
    void setUp() {
        registry = new ToolRegistry();
        manager = new ToolChainManager(registry);

        // === 注册三个演示工具 ===

        // 工具1：greet — 打招呼
        registry.registerFunction("greet", "向指定名字打招呼", params -> {
            String name = (String) params.getOrDefault("input", "World");
            return ToolResponse.success("你好, " + name + "！");
        });

        // 工具2：count — 统计字符数
        registry.registerFunction("count", "统计文本的字符长度", params -> {
            String text = (String) params.getOrDefault("input", "");
            return ToolResponse.success("文本长度: " + text.length() + " 字符");
        });

        // 工具3：translate — 模拟翻译
        registry.registerFunction("translate", "将文本翻译为大写风格", params -> {
            String text = (String) params.getOrDefault("input", "");
            return ToolResponse.success("[翻译结果] " + text.toUpperCase());
        });
    }

    // ==================== 核心流程演示 ====================

    @Test
    @DisplayName("① 基本流程：两步链 — 打招呼 → 统计长度，展示变量传递")
    void shouldExecuteTwoStepChain() {
        // ── 编排工具链 ──
        // 步骤1: greet 处理用户输入，输出存为 {greeting}
        // 步骤2: count 引用 {greeting} 作为输入
        ToolChain chain = new ToolChain("demo", "演示链：打招呼后统计字符数");
        chain.addStep("greet", "{input}", "greeting")   // greet("小明") → "你好, 小明！" → context["greeting"]
             .addStep("count", "{greeting}", "final");   // count("你好, 小明！") → "文本长度: 7 字符"

        manager.registerChain(chain);

        // ── 执行 ──
        String result = manager.executeChain("demo", "小明");

        // ── 验证 ──
        System.out.println("🔗 演示链结果: " + result);
        assertTrue(result.contains("文本长度"), "最终结果应包含统计信息");
        assertTrue(result.contains("7"), "「你好, 小明！」应为 7 个字符");
    }

    @Test
    @DisplayName("② 三步链：翻译 → 统计，展示多步骤串联")
    void shouldExecuteThreeStepChain() {
        // 步骤1: translate({input}) → {translated}
        // 步骤2: greet({translated}) → {greeting}
        // 步骤3: count({greeting}) → final
        ToolChain chain = new ToolChain("translate-demo", "翻译+打招呼+统计");
        chain.addStep("translate", "{input}", "translated")
             .addStep("greet", "{translated}", "greeting")
             .addStep("count", "{greeting}", "final");

        manager.registerChain(chain);

        String result = manager.executeChain("translate-demo", "hello");

        System.out.println("🔗 三步链结果: " + result);
        assertTrue(result.contains("文本长度"), "最终结果应包含字符统计");
    }

    // ==================== 错误处理 ====================

    @Test
    @DisplayName("③ 错误处理：引用不存在的变量时返回错误消息")
    void shouldHandleMissingVariable() {
        ToolChain chain = new ToolChain("broken-chain", "缺失变量的链条");
        chain.addStep("greet", "{input}", "greeting")
             .addStep("count", "{nonexistent}", "final");  // {nonexistent} 不存在！

        manager.registerChain(chain);

        String result = manager.executeChain("broken-chain", "测试");

        System.out.println("🔗 错误链结果: " + result);
        assertTrue(result.contains("未在上下文中找到"), "应提示变量缺失");
    }

    // ==================== 链信息查询 ====================

    @Test
    @DisplayName("④ 元数据：查询已注册的工具链信息")
    void shouldListChainInfo() {
        ToolChain chain = new ToolChain("info-chain", "信息查询演示");
        chain.addStep("greet", "{input}", "a")
             .addStep("count", "{a}", "b")
             .addStep("translate", "{b}", "c");

        manager.registerChain(chain);

        // 查询链列表
        List<String> names = manager.listChainNames();
        assertTrue(names.contains("info-chain"));

        // 查询链详情
        Map<String, Object> info = manager.listChains().getFirst();
        assertEquals("info-chain", info.get("name"));
        assertEquals(3, info.get("steps"));
    }

    // ==================== 工具链注销 ====================

    @Test
    @DisplayName("⑤ 生命周期：注册 → 执行 → 注销 → 执行不存在的链")
    void shouldHandleChainLifecycle() {
        ToolChain chain = new ToolChain("temp-chain", "临时链");
        chain.addStep("greet", "{input}", "final");
        manager.registerChain(chain);

        // 首次执行成功
        String result = manager.executeChain("temp-chain", "测试");
        assertTrue(result.contains("你好"));

        // 注销
        manager.unregisterChain("temp-chain");
        assertFalse(manager.listChainNames().contains("temp-chain"));

        // 再次执行应返回错误
        String failed = manager.executeChain("temp-chain", "测试");
        assertTrue(failed.contains("不存在"));
    }

    // ==================== 直接使用 ToolChain（不经过 Manager） ====================

    @Test
    @DisplayName("⑥ 直接执行：不通过 Manager，直接调用 ToolChain.execute()")
    void shouldExecuteDirectlyWithoutManager() {
        ToolChain chain = new ToolChain("direct", "直接执行");
        chain.addStep("greet", "{input}", "greeting")
             .addStep("translate", "{greeting}", "final");

        // 直接执行，不经过 Manager
        String result = chain.execute(registry, "张三");

        System.out.println("🔗 直接执行结果: " + result);
        assertTrue(result.contains("[翻译结果]"));
        assertTrue(result.contains("你好"));
        assertTrue(result.contains("张三"));
    }

    // ==================== 带初始上下文的执行 ====================

    @Test
    @DisplayName("⑦ 初始上下文：传入预置变量供步骤引用")
    void shouldExecuteWithInitialContext() {
        ToolChain chain = new ToolChain("ctx-demo", "带初始上下文");
        chain.addStep("greet", "尊贵的{title} {input}先生/女士", "greeting")
             .addStep("count", "{greeting}", "final");

        manager.registerChain(chain);

        // 传入初始上下文，包含 {title} 变量
        Map<String, Object> context = Map.of("title", "博士");
        String result = manager.executeChain("ctx-demo", "李四", context);

        System.out.println("🔗 初始上下文结果: " + result);
        assertTrue(result.contains("文本长度"), "应正常执行");
    }
}
