package com.helloagents.tools;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 工具链 — 支持多个工具的顺序执行，步骤间可通过变量引用传递数据。
 * <p>
 * 每个步骤的输出存入上下文，后续步骤可通过 {@code {key}} 模板变量引用。
 * 典型场景：搜索 → 分析 → 计算 等需要多工具协作的流程。
 *
 * <pre>{@code
 * ToolChain chain = new ToolChain("research", "搜索并分析");
 * chain.addStep("search", "{input}", "search_result");
 * chain.addStep("calculator", "根据以下信息计算: {search_result}", "calc_result");
 *
 * ToolChainManager manager = new ToolChainManager(registry);
 * manager.registerChain(chain);
 * String result = manager.executeChain("research", "Java 21 新特性");
 * }</pre>
 */
public class ToolChain {

    private static final Logger log = LoggerFactory.getLogger(ToolChain.class);
    private static final Pattern VAR_PATTERN = Pattern.compile("\\{(\\w+)}");

    private final String name;
    private final String description;
    private final List<Step> steps = new ArrayList<>();

    /**
     * @param name        工具链名称
     * @param description 工具链描述
     */
    public ToolChain(String name, String description) {
        this.name = name;
        this.description = description;
    }

    /**
     * 添加一个执行步骤。
     *
     * @param toolName       工具名称（需已在 ToolRegistry 中注册）
     * @param inputTemplate  输入模板，支持 {@code {variable}} 变量替换
     * @param outputKey      输出结果的键名，用于后续步骤引用（默认 step_N_result）
     * @return this（链式调用）
     */
    public ToolChain addStep(String toolName, String inputTemplate, String outputKey) {
        String key = outputKey != null ? outputKey : "step_" + steps.size() + "_result";
        steps.add(new Step(toolName, inputTemplate, key));
        return this;
    }

    /**
     * 添加一个执行步骤（自动生成 outputKey）。
     */
    public ToolChain addStep(String toolName, String inputTemplate) {
        return addStep(toolName, inputTemplate, null);
    }

    /**
     * 执行工具链。
     *
     * @param registry      工具注册表
     * @param initialInput  初始输入
     * @param initialContext 初始上下文（可为 null）
     * @return 最后一个步骤的执行结果
     */
    public String execute(ToolRegistry registry, String initialInput, Map<String, Object> initialContext) {
        Map<String, Object> context = new LinkedHashMap<>();
        if (initialContext != null) {
            context.putAll(initialContext);
        }
        context.put("input", initialInput);

        log.info("🔗 开始执行工具链: {}", name);

        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            int stepNum = i + 1;

            // 替换模板变量
            String toolInput;
            try {
                toolInput = resolveTemplate(step.inputTemplate, context);
            } catch (IllegalArgumentException e) {
                String errMsg = "工具链 '" + name + "' 步骤 " + stepNum + " 失败: " + e.getMessage();
                log.error("❌ {}", errMsg);
                return "❌ " + errMsg;
            }

            String shortInput = toolInput.length() > 50 ? toolInput.substring(0, 50) + "..." : toolInput;
            log.info("  步骤 {}: 使用 {} 处理 '{}'", stepNum, step.toolName, shortInput);

            // 执行工具
            ToolResponse response = registry.executeTool(step.toolName, toolInput);
            String resultText = response.getText();
            context.put(step.outputKey, resultText);

            log.info("  ✅ 步骤 {} 完成，结果长度: {} 字符", stepNum, resultText.length());
        }

        String finalResult = (String) context.get(steps.get(steps.size() - 1).outputKey);
        log.info("🎉 工具链 '{}' 执行完成", name);
        return finalResult;
    }

    /**
     * 执行工具链（无初始上下文）。
     */
    public String execute(ToolRegistry registry, String initialInput) {
        return execute(registry, initialInput, null);
    }

    /**
     * 替换模板中的 {@code {variable}} 占位符。
     */
    private String resolveTemplate(String template, Map<String, Object> context) {
        Matcher matcher = VAR_PATTERN.matcher(template);
        StringBuilder result = new StringBuilder();

        while (matcher.find()) {
            String varName = matcher.group(1);
            Object value = context.get(varName);
            if (value == null) {
                throw new IllegalArgumentException("模板变量 {" + varName + "} 未在上下文中找到");
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(value.toString()));
        }
        matcher.appendTail(result);

        return result.toString();
    }

    // ==================== 内部类 ====================

    private record Step(String toolName, String inputTemplate, String outputKey) {}

    // ==================== Getter ====================

    public String getName() { return name; }
    public String getDescription() { return description; }
    public int getStepCount() { return steps.size(); }
    public List<Map<String, String>> getSteps() {
        List<Map<String, String>> result = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            Step s = steps.get(i);
            result.add(Map.of(
                    "index", String.valueOf(i + 1),
                    "tool_name", s.toolName,
                    "input_template", s.inputTemplate,
                    "output_key", s.outputKey
            ));
        }
        return result;
    }
}
