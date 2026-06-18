# HelloAgents-Java

> ☕ **Java 版多智能体框架** — 工具响应协议、上下文工程、会话持久化、子代理机制等核心能力

[![Java 21](https://img.shields.io/badge/Java-21-blue.svg)](https://openjdk.org/projects/jdk/21/)
[![Spring Boot 3.4](https://img.shields.io/badge/Spring%20Boot-3.4-brightgreen.svg)](https://spring.io/projects/spring-boot)
[![License: CC BY-NC-SA 4.0](https://img.shields.io/badge/License-CC%20BY--NC--SA%204.0-lightgrey.svg)](https://creativecommons.org/licenses/by-nc-sa/4.0/)

本项目是 [HelloAgents](https://github.com/jjyaoao/HelloAgents.git) 的 **Java 语言重实现版本**，基于 Spring Boot 3.4 + Java 21 构建，提供工具响应协议、上下文工程、会话持久化、子代理机制等核心能力。

---



## ✨ 核心能力

| # | 能力 | Java 实现 |
|---|------|----------|
| 1 | **ToolResponse 协议** | `ToolResponse` — 统一 SUCCESS/PARTIAL/ERROR 三态响应 |
| 2 | **上下文工程** | `HistoryManager` + `TokenCounter` + `ObservationTruncator` |
| 3 | **会话持久化** | `SessionStore` — JSON 原子写入保存/恢复 |
| 4 | **子代理机制** | `TaskTool` — 隔离子代理执行 |
| 5 | **熔断器** | `CircuitBreaker` — 连续失败自动禁用工具 |
| 6 | **Function Calling 架构** | OpenAI 兼容 Function Calling（无需正则解析） |
| 7 | **4 种 Agent 范式** | Simple / ReAct / Reflection / PlanSolve |
| 8 | **可观测性** | `TraceLogger` — JSONL + HTML 双格式追踪 |
| 9 | **流式输出** | `StreamEvent` / `StreamBuffer` — SSE 格式支持 |
| 10 | **内置工具** | Calculator / Read / Write / TaskTool |
| 11 | **生命周期事件** | `EventType` / `AgentEvent` — 可扩展的钩子系统 |
| 12 | **Spring Boot 集成** | 自动配置、REST API、配置绑定 |

---

## 🚀 快速开始

### 环境要求

- **JDK 21+**（推荐 Corretto 21）
- **Maven 3.9+**
- 一个兼容 OpenAI 接口的 LLM 服务（DeepSeek、OpenAI、Qwen 等）

### 配置

#### 方式一：环境变量

```bash
export HELLOAGENTS_LLM_MODEL=deepseek-v4-flash
export HELLOAGENTS_LLM_API_KEY=sk-xxxx
export HELLOAGENTS_LLM_BASE_URL=https://api.deepseek.com
```

#### 方式二：`application.yml`

```yaml
helloagents:
  llm:
    model: deepseek-v4-flash
    api-key: sk-xxxx
    base-url: https://api.deepseek.com
    temperature: 0.7
    timeout: 60
```

### 启动

```bash
JAVA_HOME=/path/to/jdk21 mvn spring-boot:run
```

### 基本使用（代码中调用）

```java
import com.helloagents.core.llm.HelloAgentsLLM;
import com.helloagents.agents.ReActAgent;
import com.helloagents.tools.ToolRegistry;
import com.helloagents.tools.builtin.CalculatorTool;
import com.helloagents.tools.builtin.ReadTool;

// 创建 LLM 客户端
HelloAgentsLLM llm = new HelloAgentsLLM(
    "deepseek-v4-flash", "sk-xxx", "https://api.deepseek.com",
    0.7, null, 60
);

// 注册工具
ToolRegistry registry = new ToolRegistry();
registry.registerTool(new CalculatorTool());
registry.registerTool(new ReadTool());

// 创建 Agent
ReActAgent agent = new ReActAgent("assistant", llm, null, null, registry, 5);

// 运行
String result = agent.run("计算 2+3*4 的值");
System.out.println(result);
```

---

## 🏗️ 项目结构

```
HelloAgents-Java/
├── pom.xml
├── src/
│   ├── main/java/com/helloagents/
│   │   ├── HelloAgentsApplication.java       # Spring Boot 启动入口
│   │   ├── core/                              # 核心组件
│   │   │   ├── llm/
│   │   │   │   ├── HelloAgentsLLM.java        # 统一 LLM 客户端
│   │   │   │   ├── LLMResponse.java           # 非流式响应对象
│   │   │   │   ├── LLMToolResponse.java       # 工具调用响应
│   │   │   │   ├── ToolCall.java              # 工具调用对象
│   │   │   │   ├── StreamStats.java           # 流式统计
│   │   │   │   └── adapter/
│   │   │   │       ├── BaseLLMAdapter.java    # 适配器基类
│   │   │   │       └── OpenAIAdapter.java     # OpenAI 兼容适配器
│   │   │   ├── message/Message.java           # 消息系统
│   │   │   ├── config/HelloAgentsConfig.java  # 配置绑定
│   │   │   ├── exceptions/                    # 异常体系
│   │   │   ├── streaming/                     # SSE 流式输出
│   │   │   └── lifecycle/                     # 生命周期事件
│   │   ├── agents/                            # Agent 实现
│   │   │   ├── Agent.java                     # 抽象基类
│   │   │   ├── SimpleAgent.java               # 简单对话
│   │   │   ├── ReActAgent.java                # ReAct 推理循环
│   │   │   ├── ReflectionAgent.java           # 自我反思优化
│   │   │   ├── PlanSolveAgent.java            # 规划-执行
│   │   │   └── factory/AgentFactory.java      # Agent 工厂
│   │   ├── tools/                             # 工具系统
│   │   │   ├── Tool.java                      # 工具接口
│   │   │   ├── ToolResponse.java              # 统一响应协议
│   │   │   ├── ToolStatus.java                # 状态枚举
│   │   │   ├── ToolRegistry.java              # 注册中心
│   │   │   ├── ToolErrorCode.java             # 错误码
│   │   │   ├── ToolParameter.java             # 参数定义
│   │   │   ├── CircuitBreaker.java            # 熔断器
│   │   │   └── builtin/                       # 内置工具
│   │   │       ├── CalculatorTool.java        # 计算器
│   │   │       ├── ReadTool.java              # 文件读取
│   │   │       ├── WriteTool.java             # 文件写入
│   │   │       └── TaskTool.java              # 子代理
│   │   ├── context/                           # 上下文工程
│   │   │   ├── HistoryManager.java            # 历史管理
│   │   │   ├── TokenCounter.java              # Token 计数
│   │   │   └── ObservationTruncator.java      # 输出截断
│   │   ├── observability/TraceLogger.java     # 双格式追踪
│   │   ├── session/SessionStore.java          # 会话持久化
│   │   ├── config/                            # Spring Boot 自动配置
│   │   │   ├── HelloAgentsAutoConfiguration.java
│   │   │   └── HelloAgentsWebConfig.java
│   │   └── controller/AgentController.java    # REST API
│   └── main/resources/application.yml
│   └── test/java/com/helloagents/
│       └── HelloAgentsApplicationTests.java
```

---

## 🎯 Agent 类型

| Agent | 描述 | 适用场景 |
|-------|------|----------|
| **SimpleAgent** | 纯对话 + 可选 Function Calling | 聊天、问答 |
| **ReActAgent** | 推理 → 行动 → 观察循环 | 复杂问题求解、带工具调用 |
| **ReflectionAgent** | 执行 → 反思 → 优化迭代 | 代码生成、文档写作、分析报告 |
| **PlanSolveAgent** | 规划器 + 执行器两阶段 | 多步骤复杂任务 |

---

## 🔧 REST API

启动后可通过 HTTP 接口调用 Agent：

### Postman / curl 示例

```bash
# ReAct Agent
curl -X POST http://localhost:8080/api/agents/react \
  -H "Content-Type: application/json" \
  -d '{"input": "计算 2+3*4 的结果"}'

# Simple Agent
curl -X POST http://localhost:8080/api/agents/simple \
  -H "Content-Type: application/json" \
  -d '{"input": "你好，请介绍一下你自己"}'

# Reflection Agent
curl -X POST http://localhost:8080/api/agents/reflection \
  -H "Content-Type: application/json" \
  -d '{"input": "写一首关于春天的诗"}'

# Plan & Solve Agent
curl -X POST http://localhost:8080/api/agents/plan \
  -H "Content-Type: application/json" \
  -d '{"input": "分析当前项目的代码结构"}'

# 健康检查
curl http://localhost:8080/api/agents/health
```

### 响应格式

```json
{
  "session_id": "a1b2c3d4",
  "output": "计算结果: 14",
  "agent_type": "ReActAgent"
}
```

---

## 🧩 扩展指南

### 添加自定义工具

```java
import com.helloagents.tools.*;
import java.util.List;
import java.util.Map;

public class WeatherTool extends Tool {
    public WeatherTool() {
        super("get_weather", "查询指定城市的天气");
    }

    @Override
    public ToolResponse run(Map<String, Object> params) {
        String city = (String) params.get("city");
        // 调用天气 API...
        return ToolResponse.success(city + "的天气：晴，25°C");
    }

    @Override
    public List<ToolParameter> getParameters() {
        return List.of(
            new ToolParameter("city", "string", "城市名称", true)
        );
    }
}

// 注册
registry.registerTool(new WeatherTool());
```

### 添加新 LLM 适配器

在 `core/llm/adapter/` 下继承 `BaseLLMAdapter`，实现三个核心方法：

- `invoke()` — 非流式调用
- `streamInvoke()` — 流式调用
- `invokeWithTools()` — Function Calling

然后修改 `HelloAgentsLLM.createAdapter()` 根据 `baseUrl` 自动选择适配器。

---

## ⚙️ 配置参考

完整配置项（`application.yml`）：

```yaml
helloagents:
  llm:
    model: deepseek-chat
    api-key: ""
    base-url: https://api.deepseek.com
    timeout: 60
    temperature: 0.7
  context:
    context-window: 128000
    compression-threshold: 0.8
    min-retain-rounds: 10
    tool-output-max-lines: 2000
    tool-output-max-bytes: 51200
    tool-output-truncate-direction: head
  observability:
    trace-enabled: true
    trace-dir: memory/traces
    trace-sanitize: true
  session:
    enabled: true
    session-dir: memory/sessions
  subagent:
    enabled: true
    max-steps: 15
  circuit-breaker:
    enabled: true
    failure-threshold: 3
    recovery-timeout: 300
```

---

## 📄 许可证

本项目采用 [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/) 许可证。

**许可证要点**：
- ✅ **署名** (Attribution): 使用时需要注明原作者
- ✅ **相同方式共享** (ShareAlike): 修改后的作品需使用相同许可证
- ⚠️ **非商业性使用** (NonCommercial): 不得用于商业目的

---

<div align="center">

**HelloAgents-Java** — 让 Java 开发者也能享受智能体开发的乐趣 🚀
</div>
