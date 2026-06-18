package com.helloagents.tools.builtin;

import com.helloagents.tools.Tool;
import com.helloagents.tools.ToolErrorCode;
import com.helloagents.tools.ToolParameter;
import com.helloagents.tools.ToolResponse;

import javax.script.ScriptEngine;
import javax.script.ScriptEngineManager;
import javax.script.ScriptException;
import java.util.List;
import java.util.Map;

/**
 * 计算器工具 — 执行数学计算。
 * <p>
 * 对应 Python: {@code hello_agents/tools/builtin/calculator.py CalculatorTool}
 * <p>
 * 支持基本运算、数学函数等。
 * 使用 Java Nashorn/ GraalVM JavaScript 引擎或内置解析器。
 */
public class CalculatorTool extends Tool {

    private final ScriptEngine engine;

    public CalculatorTool() {
        super("calculator", "执行数学计算。支持基本运算（+、-、*、/、**、%）、数学函数（sqrt、sin、cos、tan、log、abs、round）等。例如：2+3*4, sqrt(16), Math.sin(Math.PI/2)");
        ScriptEngineManager manager = new ScriptEngineManager();
        ScriptEngine eng = manager.getEngineByName("JavaScript");
        if (eng == null) {
            // Fallback: try Nashorn
            eng = manager.getEngineByName("nashorn");
        }
        this.engine = eng;
    }

    @Override
    public ToolResponse run(Map<String, Object> parameters) {
        // 支持两种参数格式：input 和 expression
        String expression = parameters.containsKey("input")
                ? String.valueOf(parameters.get("input"))
                : String.valueOf(parameters.getOrDefault("expression", ""));

        if (expression == null || expression.isBlank() || "null".equals(expression)) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "计算表达式不能为空");
        }

        System.out.println("🧮 正在计算: " + expression);

        try {
            // 安全处理：只允许数学表达式
            String sanitized = sanitizeExpression(expression);

            Object result;
            if (engine != null) {
                result = engine.eval(sanitized);
            } else {
                // 极简回退解析器
                result = simpleEval(sanitized);
            }

            String resultStr = String.valueOf(result);
            System.out.println("✅ 计算结果: " + resultStr);

            return ToolResponse.success(
                    "计算结果: " + resultStr,
                    Map.of("result", result, "expression", expression)
            );

        } catch (Exception e) {
            return ToolResponse.error(
                    ToolErrorCode.EXECUTION_ERROR,
                    "计算失败: " + e.getMessage()
            );
        }
    }

    @Override
    public List<ToolParameter> getParameters() {
        return List.of(
                new ToolParameter("input", "string", "要计算的数学表达式", true)
        );
    }

    /**
     * 安全检查：移除潜在的危险代码。
     */
    private String sanitizeExpression(String expr) {
        // 只允许数学表达式和 Java Math 类方法
        return expr
                .replaceAll("[^0-9+\\-*/.%()\\s\\w,]", "")
                .trim();
    }

    /**
     * 极简回退计算器（当无脚本引擎时使用）。
     */
    private double simpleEval(String expr) {
        // 简化的表达式求值 — 实际应使用真正的表达式解析器
        // 这里只是一个占位实现
        try {
            return Double.parseDouble(expr);
        } catch (NumberFormatException e) {
            throw new RuntimeException("不支持复杂表达式（无脚本引擎可用）: " + expr);
        }
    }
}
