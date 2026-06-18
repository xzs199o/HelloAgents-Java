package com.helloagents.tools.builtin;

import com.helloagents.tools.Tool;
import com.helloagents.tools.ToolErrorCode;
import com.helloagents.tools.ToolParameter;
import com.helloagents.tools.ToolResponse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;

/**
 * 文件写入工具 — 创建/覆盖文件。
 * <p>
 * 对应 Python: {@code hello_agents/tools/builtin/file_tools.py WriteTool}
 * <p>
 * 支持原子写入（临时文件 + 重命名）和自动备份。
 */
public class WriteTool extends Tool {

    public WriteTool() {
        super("write", "创建或覆盖文件。支持原子写入和自动备份。");
    }

    @Override
    public ToolResponse run(Map<String, Object> parameters) {
        String filePath = String.valueOf(parameters.getOrDefault("file_path",
                parameters.getOrDefault("input", "")));
        String content = String.valueOf(parameters.getOrDefault("content", ""));

        if (filePath == null || filePath.isBlank() || "null".equals(filePath)) {
            return ToolResponse.error(ToolErrorCode.INVALID_PARAM, "文件路径不能为空");
        }

        Path path = Paths.get(filePath);

        try {
            // 确保父目录存在
            Path parent = path.getParent();
            if (parent != null && !Files.exists(parent)) {
                Files.createDirectories(parent);
            }

            // 备份原始文件（如果存在）
            if (Files.exists(path)) {
                Path backup = Paths.get(filePath + ".bak");
                Files.copy(path, backup, StandardCopyOption.REPLACE_EXISTING);
            }

            // 原子写入：先写临时文件，再重命名
            Path tempFile = Files.createTempFile("write_", ".tmp");
            Files.writeString(tempFile, content);
            Files.move(tempFile, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);

            return ToolResponse.success(
                    "文件写入成功: " + filePath,
                    Map.of(
                            "file_path", filePath,
                            "bytes_written", content.getBytes().length,
                            "lines", content.split("\n").length
                    )
            );

        } catch (IOException e) {
            return ToolResponse.error(
                    ToolErrorCode.EXECUTION_ERROR,
                    "文件写入失败: " + e.getMessage()
            );
        }
    }

    @Override
    public List<ToolParameter> getParameters() {
        return List.of(
                new ToolParameter("file_path", "string", "要写入的文件路径", true),
                new ToolParameter("content", "string", "文件内容", true)
        );
    }
}
