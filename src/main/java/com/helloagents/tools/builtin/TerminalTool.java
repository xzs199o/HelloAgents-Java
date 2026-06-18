package com.helloagents.tools.builtin;

import com.helloagents.tools.Tool;
import com.helloagents.tools.ToolErrorCode;
import com.helloagents.tools.ToolParameter;
import com.helloagents.tools.ToolResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

/**
 * TerminalTool — 为智能体提供安全的命令行执行能力。
 * <p>
 * 对应 Python: {@code hello_agents/tools/builtin/terminal_tool.py TerminalTool}
 * <p>
 * 支持常用的文件系统和文本处理命令，同时通过多层安全机制确保系统安全：
 * <ol>
 *   <li><b>命令白名单</b> — 只允许安全的只读命令</li>
 *   <li><b>工作目录限制（沙箱）</b> — 只能访问指定目录</li>
 *   <li><b>超时控制</b> — 防止无限循环或资源耗尽</li>
 *   <li><b>输出大小限制</b> — 防止内存溢出</li>
 * </ol>
 * <p>
 * 支持的操作：
 * <ul>
 *   <li><b>run</b> — 执行命令（唯一操作）</li>
 * </ul>
 */
public class TerminalTool extends Tool {

    private static final Logger log = LoggerFactory.getLogger(TerminalTool.class);

    // ==================== 命令白名单 ====================

    private static final Set<String> ALLOWED_COMMANDS = Set.of(
            // 文件列表与信息
            "ls", "dir", "tree",
            // 文件内容查看
            "cat", "head", "tail", "less", "more",
            // 文件搜索
            "find", "grep", "egrep", "fgrep",
            // 文本处理
            "wc", "sort", "uniq", "cut", "awk", "sed",
            // 目录操作
            "pwd", "cd",
            // 文件信息
            "file", "stat", "du", "df",
            // 其他
            "echo", "which", "whereis"
    );

    /** 工作空间根目录 */
    private final Path workspace;

    /** 当前工作目录 */
    private Path currentDir;

    /** 命令超时（秒） */
    private final long timeout;

    /** 最大输出字节数 */
    private final int maxOutputSize;

    /** 是否允许 cd */
    private final boolean allowCd;

    // ==================== 构造方法 ====================

    public TerminalTool(String workspace) {
        this(workspace, 30, 10 * 1024 * 1024, true);
    }

    public TerminalTool(String workspace, long timeout) {
        this(workspace, timeout, 10 * 1024 * 1024, true);
    }

    public TerminalTool(String workspace, long timeout, int maxOutputSize, boolean allowCd) {
        super("terminal",
                "终端工具 — 提供安全的命令行执行能力，支持文件系统和文本处理命令。"
                        + "操作: run(执行命令)。"
                        + "安全限制: 命令白名单、工作目录沙箱、超时控制、输出大小限制。",
                false);

        Path wsPath = Paths.get(workspace).toAbsolutePath().normalize();
        try {
            Files.createDirectories(wsPath);
        } catch (IOException e) {
            throw new RuntimeException("无法创建工作目录: " + wsPath, e);
        }

        this.workspace = wsPath;
        this.currentDir = wsPath;
        this.timeout = timeout;
        this.maxOutputSize = maxOutputSize;
        this.allowCd = allowCd;
    }

    // ==================== 参数定义 ====================

    @Override
    public List<ToolParameter> getParameters() {
        return List.of(
                new ToolParameter("command", "string",
                        "要执行的命令。只允许白名单中的命令: " +
                                String.join(", ", ALLOWED_COMMANDS), true)
        );
    }

    // ==================== 入口 ====================

    @Override
    public ToolResponse run(Map<String, Object> parameters) {
        String command = parameters.containsKey("command")
                ? String.valueOf(parameters.get("command"))
                : "";

        if (command.isBlank()) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM,
                    "缺少必要参数: command");
        }

        try {
            // 解析命令（提取第一个词作为命令名）
            String trimmed = command.trim();
            String cmdName = trimmed.split("\\s+")[0].toLowerCase();

            // 白名单检查
            if (!ALLOWED_COMMANDS.contains(cmdName)) {
                String allowedList = ALLOWED_COMMANDS.stream()
                        .sorted()
                        .collect(Collectors.joining(", "));
                return ToolResponse.error(ToolErrorCode.ACCESS_DENIED,
                        "❌ 不允许的命令: " + cmdName
                                + "\n允许的命令: " + allowedList);
            }

            // 处理 cd 命令（特殊处理）
            if ("cd".equals(cmdName)) {
                return handleCd(trimmed);
            }

            // 检查路径安全性
            String safetyCheck = checkPathSafety(trimmed);
            if (safetyCheck != null) {
                return ToolResponse.error(ToolErrorCode.ACCESS_DENIED, safetyCheck);
            }

            // 执行命令
            String output = executeCommand(trimmed);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("command", command);
            data.put("current_dir", currentDir.toString());
            data.put("output_size", output.length());

            return ToolResponse.success(output, data);

        } catch (Exception e) {
            log.warn("[TerminalTool] 命令执行失败: {}", e.getMessage());
            return ToolResponse.error(ToolErrorCode.EXECUTION_ERROR,
                    "❌ 命令执行失败: " + e.getMessage());
        }
    }

    // ==================== 命令执行 ====================

    /**
     * 执行命令。
     */
    private String executeCommand(String command) throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        Future<String> future = executor.submit(() -> {
            try {
                ProcessBuilder pb = new ProcessBuilder("sh", "-c", command);
                pb.directory(currentDir.toFile());
                pb.redirectErrorStream(true);

                Process process = pb.start();

                // 读取输出
                StringBuilder output = new StringBuilder();
                char[] buffer = new char[8192];
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getInputStream()))) {
                    int bytesRead;
                    int totalBytes = 0;
                    boolean truncated = false;
                    while ((bytesRead = reader.read(buffer, 0,
                            Math.min(buffer.length, maxOutputSize - totalBytes + 1))) != -1) {
                        if (totalBytes + bytesRead > maxOutputSize) {
                            int allowed = maxOutputSize - totalBytes;
                            output.append(buffer, 0, allowed);
                            truncated = true;
                            break;
                        }
                        output.append(buffer, 0, bytesRead);
                        totalBytes += bytesRead;
                    }
                    if (truncated) {
                        output.append("\n\n⚠️ 输出被截断（超过 ")
                                .append(maxOutputSize).append(" 字节）");
                    }
                }

                int exitCode = process.waitFor();
                String result = output.toString();

                if (exitCode != 0) {
                    result = "⚠️ 命令返回码: " + exitCode + "\n\n" + result;
                }

                return result.isEmpty() ? "✅ 命令执行成功（无输出）" : result;

            } catch (IOException e) {
                return "❌ 命令执行失败: " + e.getMessage();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return "❌ 命令执行被中断";
            }
        });

        try {
            return future.get(timeout, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            return "❌ 命令执行超时（超过 " + timeout + " 秒）";
        } finally {
            executor.shutdownNow();
        }
    }

    // ==================== cd 命令处理 ====================

    /**
     * 处理 cd 命令。
     */
    private ToolResponse handleCd(String command) {
        if (!allowCd) {
            return ToolResponse.error(ToolErrorCode.ACCESS_DENIED, "❌ cd 命令已禁用");
        }

        String[] parts = command.split("\\s+");
        if (parts.length < 2) {
            // cd 无参数，返回当前目录
            String result = "当前目录: " + currentDir;
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("current_dir", currentDir.toString());
            return ToolResponse.success(result, data);
        }

        String target = parts[1];
        Path newDir;

        switch (target) {
            case ".." -> newDir = currentDir.getParent();
            case "." -> newDir = currentDir;
            case "~" -> newDir = workspace;
            default -> {
                Path resolved = currentDir.resolve(target).normalize();
                newDir = resolved;
            }
        }

        if (newDir == null) {
            return ToolResponse.error(ToolErrorCode.ACCESS_DENIED,
                    "❌ 已到达文件系统根目录，无法继续向上");
        }

        // 检查是否在工作目录内
        try {
            newDir.toRealPath().startsWith(workspace.toRealPath());
        } catch (IOException e) {
            return ToolResponse.error(ToolErrorCode.ACCESS_DENIED,
                    "❌ 不允许访问工作目录外的路径: " + newDir);
        }

        if (!newDir.startsWith(workspace)) {
            return ToolResponse.error(ToolErrorCode.ACCESS_DENIED,
                    "❌ 不允许访问工作目录外的路径: " + newDir);
        }

        // 检查目录是否存在
        if (!Files.exists(newDir)) {
            return ToolResponse.error(ToolErrorCode.NOT_FOUND,
                    "❌ 目录不存在: " + newDir);
        }

        if (!Files.isDirectory(newDir)) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM,
                    "❌ 不是目录: " + newDir);
        }

        currentDir = newDir;

        String result = "✅ 切换到目录: " + currentDir;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("current_dir", currentDir.toString());

        return ToolResponse.success(result, data);
    }

    // ==================== 安全检查 ====================

    /**
     * 检查命令中是否包含试图访问沙箱外路径的表达式。
     *
     * @return 如果检测到不安全路径，返回错误信息；否则返回 null
     */
    private String checkPathSafety(String command) {
        // 检查绝对路径访问
        String[] tokens = command.split("\\s+");
        for (String token : tokens) {
            if (token.startsWith("/")) {
                Path absPath = Paths.get(token).normalize();
                try {
                    if (!absPath.startsWith(workspace)) {
                        return "❌ 不允许访问工作目录外的路径: " + token
                                + "\n工作目录: " + workspace;
                    }
                } catch (Exception e) {
                    return "❌ 路径解析失败: " + token;
                }
            }

            // 检查 .. 逃逸
            if (token.contains("..")) {
                Path resolved = currentDir.resolve(token).normalize();
                try {
                    if (!resolved.startsWith(workspace)) {
                        return "❌ 不允许访问工作目录外的路径: " + token;
                    }
                } catch (Exception e) {
                    return "❌ 路径解析失败: " + token;
                }
            }
        }
        return null;
    }

    // ==================== Getter ====================

    public Path getWorkspace() {
        return workspace;
    }

    public Path getCurrentDir() {
        return currentDir;
    }

    public Set<String> getAllowedCommands() {
        return Collections.unmodifiableSet(ALLOWED_COMMANDS);
    }
}
