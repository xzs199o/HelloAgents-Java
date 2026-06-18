package com.helloagents.tools.builtin;

import com.helloagents.tools.Tool;
import com.helloagents.tools.ToolErrorCode;
import com.helloagents.tools.ToolParameter;
import com.helloagents.tools.ToolResponse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

/**
 * 文件读取工具 — 读取文件/目录内容。
 * <p>
 * 对应 Python: {@code hello_agents/tools/builtin/file_tools.py ReadTool}
 */
public class ReadTool extends Tool {

    public ReadTool() {
        super("read", "读取文件或目录内容。支持行范围读取（offset/limit）。");
    }

    @Override
    public ToolResponse run(Map<String, Object> parameters) {
        String filePath = String.valueOf(parameters.getOrDefault("file_path",
                parameters.getOrDefault("input", "")));

        if (filePath == null || filePath.isBlank() || "null".equals(filePath)) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "文件路径不能为空");
        }

        Path path = Paths.get(filePath);

        try {
            if (Files.isDirectory(path)) {
                return readDirectory(path);
            } else {
                return readFile(path, parameters);
            }
        } catch (IOException e) {
            return ToolResponse.error(
                    ToolErrorCode.NOT_FOUND,
                    "文件读取失败: " + e.getMessage()
            );
        }
    }

    private ToolResponse readFile(Path path, Map<String, Object> parameters) throws IOException {
        List<String> lines = Files.readAllLines(path);

        int offset = parameters.containsKey("offset") ? ((Number) parameters.get("offset")).intValue() : 0;
        int limit = parameters.containsKey("limit") ? ((Number) parameters.get("limit")).intValue() : lines.size();

        int start = Math.min(offset, lines.size());
        int end = Math.min(offset + limit, lines.size());

        List<String> selectedLines = lines.subList(start, end);
        String content = String.join("\n", selectedLines);

        return ToolResponse.success(
                content,
                Map.of(
                        "file_path", path.toString(),
                        "total_lines", lines.size(),
                        "start_line", start + 1,
                        "end_line", end,
                        "file_size", Files.size(path)
                )
        );
    }

    private ToolResponse readDirectory(Path path) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (var stream = Files.list(path)) {
            stream.forEach(p -> {
                String type = Files.isDirectory(p) ? "📁" : "📄";
                sb.append(type).append(" ").append(p.getFileName()).append("\n");
            });
        }

        return ToolResponse.success(
                sb.toString(),
                Map.of("directory", path.toString(), "type", "directory")
        );
    }

    @Override
    public List<ToolParameter> getParameters() {
        return List.of(
                new ToolParameter("file_path", "string", "文件或目录的绝对路径", true),
                new ToolParameter("offset", "integer", "起始行号（从 0 开始）", false),
                new ToolParameter("limit", "integer", "最大读取行数", false)
        );
    }
}
