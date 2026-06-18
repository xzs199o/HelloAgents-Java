package com.helloagents.tools.builtin.rag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * 多模态文档转换器 — 将任意格式文档统一转换为 Markdown 文本。
 * <p>
 * 对应 Python: {@code _convert_to_markdown()} / MarkItDown
 * <p>
 * 使用 Apache Tika 作为核心引擎，支持格式：
 * <ul>
 *   <li>文档：PDF、Word (.docx)、Excel (.xlsx)、PowerPoint (.pptx)</li>
 *   <li>文本：TXT、CSV、JSON、XML、HTML</li>
 *   <li>代码：.java, .py, .js 等（语法高亮 Markdown）</li>
 *   <li>图像：JPG、PNG、GIF — 通过 Tika OCR + Tesseract（需安装）</li>
 * </ul>
 * <p>
 * 设计原则：一次转换，随处分块。所有输入 → Markdown → 统一处理流程。
 */
public class DocumentConverter {

    private static final Logger log = LoggerFactory.getLogger(DocumentConverter.class);

    /** 支持的文件扩展名 → 格式分类 */
    private static final Set<String> OFFICE_EXTENSIONS = Set.of(
            ".docx", ".xlsx", ".pptx", ".doc", ".xls", ".ppt");
    private static final Set<String> TEXT_EXTENSIONS = Set.of(
            ".txt", ".csv", ".json", ".xml", ".html", ".htm", ".md", ".yaml", ".yml", ".properties");
    private static final Set<String> CODE_EXTENSIONS = Set.of(
            ".java", ".py", ".js", ".ts", ".c", ".cpp", ".h", ".hpp",
            ".go", ".rs", ".rb", ".php", ".swift", ".kt", ".scala",
            ".sh", ".bash", ".sql", ".r", ".m", ".pl");
    private static final Set<String> IMAGE_EXTENSIONS = Set.of(
            ".jpg", ".jpeg", ".png", ".gif", ".bmp", ".tiff", ".tif", ".webp");
    private static final Set<String> AUDIO_EXTENSIONS = Set.of(
            ".mp3", ".wav", ".m4a", ".flac", ".ogg");

    /** Tika 实例（懒加载，如不可用则降级） */
    private Object tika;

    /**
     * 将任意格式文件转换为 Markdown 文本。
     *
     * @param filePath 文件路径
     * @return Markdown 文本，失败返回空字符串
     */
    public String convertToMarkdown(String filePath) {
        if (filePath == null || filePath.isBlank()) {
            return "";
        }

        Path path = Path.of(filePath);
        if (!Files.exists(path)) {
            log.warn("[RAG] 文件不存在: {}", filePath);
            return "";
        }

        String ext = getExtension(filePath).toLowerCase();

        try {
            // PDF 使用 Tika 增强处理
            if (ext.equals(".pdf")) {
                return convertPdf(path);
            }

            // Office 文档
            if (OFFICE_EXTENSIONS.contains(ext)) {
                return convertOffice(path);
            }

            // 图片（通过 OCR）
            if (IMAGE_EXTENSIONS.contains(ext)) {
                return convertImage(path);
            }

            // 代码文件（语法高亮）
            if (CODE_EXTENSIONS.contains(ext)) {
                return convertCodeFile(path);
            }

            // 文本 / Markdown / HTML
            if (TEXT_EXTENSIONS.contains(ext) || ext.equals(".md")) {
                return convertTextFile(path);
            }

            // 其他类型尝试 Tika
            return convertWithTika(path);

        } catch (Exception e) {
            log.warn("[RAG] 文档转换失败 [{}]: {}, 降级为纯文本读取", ext, e.getMessage());
            return fallbackTextReader(path);
        }
    }

    /**
     * 批量转换文档。
     *
     * @param filePaths 文件路径列表
     * @return 文件路径 → Markdown 文本的映射
     */
    public Map<String, String> convertBatch(List<String> filePaths) {
        Map<String, String> results = new LinkedHashMap<>();
        for (String path : filePaths) {
            results.put(path, convertToMarkdown(path));
        }
        return results;
    }

    // ==================== 格式专用转换器 ====================

    /**
     * PDF 转换 — 使用 Tika。
     */
    private String convertPdf(Path path) {
        log.info("[RAG] 转换 PDF: {}", path.getFileName());
        String text = convertWithTika(path);
        if (text.isBlank()) {
            return fallbackTextReader(path);
        }
        // PDF 转 Markdown：保留段落结构
        return "# PDF 文档: " + path.getFileName() + "\n\n"
                + wrapAsMarkdown(text, path);
    }

    /**
     * Office 文档转换 — 使用 Tika。
     */
    private String convertOffice(Path path) {
        log.info("[RAG] 转换 Office 文档: {}", path.getFileName());
        String ext = getExtension(path.toString()).toLowerCase();
        String typeLabel = switch (ext) {
            case ".docx", ".doc" -> "Word";
            case ".xlsx", ".xls" -> "Excel";
            case ".pptx", ".ppt" -> "PowerPoint";
            default -> "Office";
        };

        String text = convertWithTika(path);
        if (text.isBlank()) {
            return fallbackTextReader(path);
        }

        return "# " + typeLabel + " 文档: " + path.getFileName() + "\n\n"
                + wrapAsMarkdown(text, path);
    }

    /**
     * 图片 OCR 转换。
     */
    private String convertImage(Path path) {
        log.info("[RAG] 转换图片: {}", path.getFileName());
        // 尝试 Tika OCR
        String text = convertWithTika(path);
        if (text.isBlank()) {
            return "![图片](" + path.toAbsolutePath() + ")\n\n*OCR 未提取到文本*";
        }
        return "## 图片: " + path.getFileName() + "\n\n![图片](" + path.toAbsolutePath() + ")\n\n"
                + "**OCR 识别内容:**\n\n" + text;
    }

    /**
     * 代码文件转换 — 语法高亮 Markdown。
     */
    private String convertCodeFile(Path path) {
        log.info("[RAG] 转换代码: {}", path.getFileName());
        String content = readFileContent(path);
        if (content.isBlank()) {
            return "";
        }

        String lang = getLanguageForExtension(getExtension(path.toString()));
        return "## 代码文件: " + path.getFileName() + "\n\n```" + lang + "\n"
                + content + "\n```\n";
    }

    /**
     * 文本文件转换。
     */
    private String convertTextFile(Path path) {
        String content = readFileContent(path);
        if (content.isBlank()) {
            return "";
        }

        String ext = getExtension(path.toString()).toLowerCase();
        if (ext.equals(".md")) {
            // Markdown 文件直接返回
            return content;
        }

        // 其他文本文件包装为 Markdown
        return "## 文件: " + path.getFileName() + "\n\n```\n" + content + "\n```\n";
    }

    // ==================== Tika 核心引擎 ====================

    /**
     * 使用 Apache Tika 解析文档。
     */
    private String convertWithTika(Path path) {
        try {
            if (tika == null) {
                tika = createTika();
            }
            if (tika == null) {
                return "";
            }

            // 通过反射调用 Tika.parseToString(File)
            java.lang.reflect.Method parseMethod = tika.getClass().getMethod("parseToString", File.class);
            Object result = parseMethod.invoke(tika, path.toFile());
            if (result instanceof String text) {
                return text.trim();
            }
            return "";
        } catch (Exception e) {
            log.debug("[RAG] Tika 解析失败: {}", e.getMessage());
            return "";
        }
    }

    /**
     * 反射创建 Tika 实例（无编译期依赖）。
     */
    private Object createTika() {
        try {
            Class<?> tikaClass = Class.forName("org.apache.tika.Tika");
            return tikaClass.getConstructor().newInstance();
        } catch (ClassNotFoundException e) {
            log.warn("[RAG] Apache Tika 未在 classpath 中找到，降级为纯文本读取");
            return null;
        } catch (Exception e) {
            log.warn("[RAG] Tika 初始化失败: {}", e.getMessage());
            return null;
        }
    }

    // ==================== 降级方案 ====================

    /**
     * 纯文本降级读取器。
     */
    private String fallbackTextReader(Path path) {
        try {
            String content = Files.readString(path, StandardCharsets.UTF_8);
            String ext = getExtension(path.toString()).toLowerCase();
            if (ext.equals(".md")) {
                return content;
            }
            return "## 文件: " + path.getFileName() + "\n\n```\n" + content + "\n```\n";
        } catch (IOException e) {
            log.warn("[RAG] 降级读取失败: {}", e.getMessage());
            return "";
        }
    }

    /**
     * 文件内容读取。
     */
    private String readFileContent(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("[RAG] 文件读取失败: {}", e.getMessage());
            return "";
        }
    }

    // ==================== 工具方法 ====================

    /**
     * 将纯文本包装为 Markdown 段落。
     */
    private String wrapAsMarkdown(String text, Path path) {
        if (text.isBlank()) return "";
        StringBuilder md = new StringBuilder();
        String[] lines = text.split("\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isBlank()) {
                md.append("\n");
            } else if (trimmed.length() > 0) {
                md.append(trimmed).append("\n\n");
            }
        }
        return md.toString().trim();
    }

    /**
     * 获取文件扩展名。
     */
    private String getExtension(String filePath) {
        int dot = filePath.lastIndexOf('.');
        return (dot >= 0) ? filePath.substring(dot) : "";
    }

    /**
     * 获取代码语言标识。
     */
    private String getLanguageForExtension(String ext) {
        return switch (ext.toLowerCase()) {
            case ".java" -> "java";
            case ".py" -> "python";
            case ".js" -> "javascript";
            case ".ts" -> "typescript";
            case ".c" -> "c";
            case ".cpp", ".cc" -> "cpp";
            case ".h", ".hpp" -> "c";
            case ".go" -> "go";
            case ".rs" -> "rust";
            case ".rb" -> "ruby";
            case ".php" -> "php";
            case ".swift" -> "swift";
            case ".kt" -> "kotlin";
            case ".scala" -> "scala";
            case ".sh", ".bash" -> "bash";
            case ".sql" -> "sql";
            case ".r" -> "r";
            case ".m" -> "matlab";
            case ".pl" -> "perl";
            default -> "";
        };
    }

    /**
     * 检查文件是否为可转换格式。
     */
    public boolean isSupported(String filePath) {
        String ext = getExtension(filePath).toLowerCase();
        return OFFICE_EXTENSIONS.contains(ext)
                || TEXT_EXTENSIONS.contains(ext)
                || CODE_EXTENSIONS.contains(ext)
                || IMAGE_EXTENSIONS.contains(ext)
                || ext.equals(".pdf")
                || ext.equals(".md");
    }
}
