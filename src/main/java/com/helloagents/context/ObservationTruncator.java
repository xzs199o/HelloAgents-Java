package com.helloagents.context;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工具输出截断器 — 统一截断工具输出，防止上下文膨胀。
 * <p>
 * 对应 Python: {@code hello_agents/context/truncator.py ObservationTruncator}
 * <p>
 * 特性：
 * <ul>
 *   <li>多方向截断（head/tail/head_tail）</li>
 *   <li>自动保存完整输出到文件</li>
 *   <li>返回截断统计信息</li>
 * </ul>
 */
public class ObservationTruncator {

    private final int maxLines;
    private final int maxBytes;
    private final String truncateDirection;
    private final String outputDir;

    public ObservationTruncator() {
        this(2000, 51200, "head", "tool-output");
    }

    /**
     * @param maxLines          最大保留行数
     * @param maxBytes          最大保留字节数
     * @param truncateDirection 截断方向 (head/tail/head_tail)
     * @param outputDir         完整输出保存目录
     */
    public ObservationTruncator(int maxLines, int maxBytes, String truncateDirection, String outputDir) {
        this.maxLines = maxLines;
        this.maxBytes = maxBytes;
        this.truncateDirection = truncateDirection;
        this.outputDir = outputDir;

        // 确保输出目录存在
        try {
            Files.createDirectories(Paths.get(outputDir));
        } catch (IOException e) {
            // ignore
        }
    }

    /**
     * 截断工具输出。
     *
     * @param toolName 工具名称
     * @param output   原始输出
     * @return 截断结果
     */
    public Map<String, Object> truncate(String toolName, String output) {
        return truncate(toolName, output, null);
    }

    /**
     * 截断工具输出。
     *
     * @param toolName 工具名称
     * @param output   原始输出
     * @param metadata 元数据（可选）
     * @return 截断结果，包含 truncated、preview、full_output_path、stats
     */
    public Map<String, Object> truncate(String toolName, String output, Map<String, Object> metadata) {
        long startTime = System.currentTimeMillis();

        String[] lines = output.split("\n", -1);
        int lineCount = lines.length;
        int byteSize = output.getBytes(StandardCharsets.UTF_8).length;

        Map<String, Object> result = new LinkedHashMap<>();

        // 检查是否需要截断
        if (lineCount <= maxLines && byteSize <= maxBytes) {
            result.put("truncated", false);
            result.put("preview", output);
            result.put("full_output_path", null);
            result.put("stats", Map.of(
                    "lines", lineCount,
                    "bytes", byteSize,
                    "time_ms", System.currentTimeMillis() - startTime
            ));
            return result;
        }

        // 需要截断
        String preview;
        switch (truncateDirection) {
            case "tail":
                preview = truncateTail(lines);
                break;
            case "head_tail":
                preview = truncateHeadTail(lines);
                break;
            case "head":
            default:
                preview = truncateHead(lines);
                break;
        }

        // 保存完整输出到文件
        String outputPath = saveFullOutput(toolName, output);

        result.put("truncated", true);
        result.put("preview", preview);
        result.put("full_output_path", outputPath);
        result.put("stats", Map.of(
                "original_lines", lineCount,
                "original_bytes", byteSize,
                "truncated_lines", preview.split("\n", -1).length,
                "time_ms", System.currentTimeMillis() - startTime
        ));

        return result;
    }

    private String truncateHead(String[] lines) {
        int headLines = Math.min(maxLines / 2, lines.length);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < headLines; i++) {
            sb.append(lines[i]).append("\n");
        }
        int remaining = lines.length - headLines;
        sb.append("\n... [").append(remaining).append(" 行被截断] ...\n");
        return sb.toString();
    }

    private String truncateTail(String[] lines) {
        int tailLines = Math.min(maxLines / 2, lines.length);
        int start = Math.max(0, lines.length - tailLines);
        int truncated = start;
        StringBuilder sb = new StringBuilder();
        sb.append("... [").append(truncated).append(" 行被截断] ...\n\n");
        for (int i = start; i < lines.length; i++) {
            sb.append(lines[i]).append("\n");
        }
        return sb.toString();
    }

    private String truncateHeadTail(String[] lines) {
        int halfLines = Math.min(maxLines / 2, lines.length / 2);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < halfLines; i++) {
            sb.append(lines[i]).append("\n");
        }
        int remaining = lines.length - halfLines * 2;
        if (remaining > 0) {
            sb.append("\n... [").append(remaining).append(" 行被截断] ...\n\n");
        }
        for (int i = Math.max(halfLines, lines.length - halfLines); i < lines.length; i++) {
            sb.append(lines[i]).append("\n");
        }
        return sb.toString();
    }

    private String saveFullOutput(String toolName, String output) {
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        String filename = toolName + "-" + timestamp + ".txt";
        Path filePath = Paths.get(outputDir, filename);
        try {
            Files.writeString(filePath, output);
            return filePath.toAbsolutePath().toString();
        } catch (IOException e) {
            return null;
        }
    }
}
