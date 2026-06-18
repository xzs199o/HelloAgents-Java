package com.helloagents.tools.builtin.rag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * Markdown 智能分块器 — 标题层次感知的语义分割。
 * <p>
 * 对应 Python: {@code _split_paragraphs_with_headings()} + {@code _chunk_paragraphs()}
 * <p>
 * 分块流程：
 * <pre>
 * Markdown 文本 → 标题层次解析 → 段落语义分割 → Token计算分块 → 重叠策略优化
 * </pre>
 * <p>
 * 利用 Markdown 的标题结构（#、##、### 等）进行精确的语义分割，
 * 确保每个分块既有语义完整性，又适合向量化处理。
 */
public class MarkdownChunker {

    private static final Logger log = LoggerFactory.getLogger(MarkdownChunker.class);

    /** 默认目标分块大小（token 数） */
    public static final int DEFAULT_CHUNK_TOKENS = 512;

    /** 默认重叠 token 数 */
    public static final int DEFAULT_OVERLAP_TOKENS = 64;

    /** 最大分块 token 数 */
    public static final int MAX_CHUNK_TOKENS = 2048;

    private final int chunkTokens;
    private final int overlapTokens;

    public MarkdownChunker() {
        this(DEFAULT_CHUNK_TOKENS, DEFAULT_OVERLAP_TOKENS);
    }

    /**
     * @param chunkTokens   目标分块大小（token 数）
     * @param overlapTokens 重叠 token 数
     */
    public MarkdownChunker(int chunkTokens, int overlapTokens) {
        this.chunkTokens = Math.min(chunkTokens, MAX_CHUNK_TOKENS);
        this.overlapTokens = Math.min(overlapTokens, this.chunkTokens / 2);
    }

    /**
     * 分块入口 — 将 Markdown 文本分割为语义完整的分块。
     *
     * @param markdown Markdown 文本
     * @return 分块列表
     */
    public List<Chunk> chunk(String markdown) {
        if (markdown == null || markdown.isBlank()) {
            return List.of();
        }

        // 第一步：按标题层次分割段落
        List<Paragraph> paragraphs = splitParagraphsWithHeadings(markdown);

        if (paragraphs.isEmpty()) {
            return List.of(new Chunk(markdown, 0, markdown.length(), null));
        }

        // 第二步：基于 Token 数量智能合并分块
        List<Chunk> chunks = chunkParagraphs(paragraphs);

        log.info("[RAG] Markdown 分块完成: {} paragraphs → {} chunks", paragraphs.size(), chunks.size());
        return chunks;
    }

    /**
     * 分块并附加上下文元数据。
     *
     * @param markdown Markdown 文本
     * @param source   来源文件路径（可选）
     * @return 带来源信息的分块列表
     */
    public List<Chunk> chunkWithSource(String markdown, String source) {
        List<Chunk> chunks = chunk(markdown);
        for (Chunk c : chunks) {
            c.setSource(source);
        }
        return chunks;
    }

    // ==================== 第一步：标题层次分割 ====================

    /**
     * 根据标题层次分割段落，保持语义完整性。
     * <p>
     * 对应 Python: {@code _split_paragraphs_with_headings()}
     */
    List<Paragraph> splitParagraphsWithHeadings(String text) {
        String[] lines = text.split("\n", -1);
        List<String> headingStack = new ArrayList<>();
        List<Paragraph> paragraphs = new ArrayList<>();
        List<String> buf = new ArrayList<>();
        int charPos = 0;

        for (String raw : lines) {
            String trimmed = raw.strip();

            if (trimmed.startsWith("#")) {
                // 遇到标题行，刷新当前段落缓冲
                flushBuffer(buf, paragraphs, headingStack, charPos);
                buf = new ArrayList<>();

                // 解析标题等级
                int level = 0;
                for (int i = 0; i < trimmed.length() && trimmed.charAt(i) == '#'; i++) {
                    level++;
                }
                String title = trimmed.substring(level).trim();

                // 更新标题栈
                if (level <= 0) level = 1;
                while (headingStack.size() >= level) {
                    headingStack.removeLast();
                }
                headingStack.add(title);

                charPos += raw.length() + 1;
                continue;
            }

            // 空行：段落结束标记
            if (trimmed.isEmpty()) {
                flushBuffer(buf, paragraphs, headingStack, charPos);
                buf = new ArrayList<>();
            } else {
                buf.add(raw);
            }
            charPos += raw.length() + 1;
        }

        // 处理最后一个缓冲
        flushBuffer(buf, paragraphs, headingStack, charPos);

        // 如果没有分段，整段作为一个段落
        if (paragraphs.isEmpty()) {
            paragraphs.add(new Paragraph(text, null, 0, text.length()));
        }

        return paragraphs;
    }

    /**
     * 刷新段落缓冲。
     */
    private void flushBuffer(List<String> buf, List<Paragraph> paragraphs,
                             List<String> headingStack, int endPos) {
        if (buf.isEmpty()) return;

        String content = String.join("\n", buf).strip();
        if (content.isEmpty()) return;

        String headingPath = headingStack.isEmpty() ? null
                : String.join(" > ", headingStack);

        paragraphs.add(new Paragraph(
                content,
                headingPath,
                Math.max(0, endPos - content.length()),
                endPos
        ));
    }

    // ==================== 第二步：Token 智能分块 ====================

    /**
     * 基于 Token 数量的智能分块，带重叠策略。
     * <p>
     * 对应 Python: {@code _chunk_paragraphs()}
     */
    List<Chunk> chunkParagraphs(List<Paragraph> paragraphs) {
        List<Chunk> chunks = new ArrayList<>();
        List<Paragraph> currentBatch = new ArrayList<>();
        int currentTokens = 0;
        int i = 0;

        while (i < paragraphs.size()) {
            Paragraph p = paragraphs.get(i);
            int pTokens = approxTokenLen(p.content());

            if (currentTokens + pTokens <= chunkTokens || currentBatch.isEmpty()) {
                currentBatch.add(p);
                currentTokens += pTokens;
                i++;
            } else {
                // 生成当前分块
                chunks.add(buildChunk(currentBatch));

                // 构建重叠部分
                currentBatch = buildOverlap(currentBatch);
                currentTokens = currentBatch.stream()
                        .mapToInt(pp -> approxTokenLen(pp.content()))
                        .sum();
            }
        }

        // 最后一个分块
        if (!currentBatch.isEmpty()) {
            chunks.add(buildChunk(currentBatch));
        }

        return chunks;
    }

    /**
     * 从段落列表构建一个分块。
     */
    private Chunk buildChunk(List<Paragraph> paragraphs) {
        String content = String.join("\n\n", paragraphs.stream()
                .map(Paragraph::content).toList());
        int start = paragraphs.getFirst().start();
        int end = paragraphs.getLast().end();
        String headingPath = null;
        for (int i = paragraphs.size() - 1; i >= 0; i--) {
            if (paragraphs.get(i).headingPath() != null) {
                headingPath = paragraphs.get(i).headingPath();
                break;
            }
        }
        return new Chunk(content, start, end, headingPath);
    }

    /**
     * 构建重叠段落列表（从尾部向前取）。
     */
    private List<Paragraph> buildOverlap(List<Paragraph> paragraphs) {
        if (overlapTokens <= 0 || paragraphs.isEmpty()) {
            return new ArrayList<>();
        }

        List<Paragraph> kept = new ArrayList<>();
        int keptTokens = 0;

        for (int i = paragraphs.size() - 1; i >= 0; i--) {
            Paragraph p = paragraphs.get(i);
            int t = approxTokenLen(p.content());
            if (keptTokens + t > overlapTokens && !kept.isEmpty()) {
                break;
            }
            kept.addFirst(p);
            keptTokens += t;
        }

        return kept;
    }

    // ==================== Token 估算 ====================

    /**
     * 近似估计 Token 长度，支持中英文混合。
     * <p>
     * 对应 Python: {@code _approx_token_len()}
     * <p>
     * CJK 字符按 1 token，其他按空白分词计数。
     */
    public static int approxTokenLen(String text) {
        if (text == null || text.isEmpty()) return 0;

        int cjkCount = 0;
        int nonCjkTokens = 0;
        boolean inWord = false;

        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (isCjk(ch)) {
                cjkCount++;
                inWord = false;
            } else if (Character.isWhitespace(ch)) {
                if (inWord) {
                    nonCjkTokens++;
                    inWord = false;
                }
            } else {
                inWord = true;
            }
        }
        if (inWord) nonCjkTokens++;

        // Markdown 语法减分（不消耗多少 token）
        int markdownPenalty = countMarkdownSyntax(text);

        return Math.max(1, cjkCount + nonCjkTokens - markdownPenalty / 3);
    }

    /**
     * 判断是否为 CJK（中日韩）字符。
     * <p>
     * 对应 Python: {@code _is_cjk()}
     */
    public static boolean isCjk(char ch) {
        int code = (int) ch;
        return (0x4E00 <= code && code <= 0x9FFF)   // CJK 统一汉字
                || (0x3400 <= code && code <= 0x4DBF)  // CJK 扩展A
                || (0x20000 <= code && code <= 0x2A6DF) // CJK 扩展B
                || (0x2A700 <= code && code <= 0x2B73F) // CJK 扩展C
                || (0x2B740 <= code && code <= 0x2B81F) // CJK 扩展D
                || (0x2B820 <= code && code <= 0x2CEAF) // CJK 扩展E
                || (0xF900 <= code && code <= 0xFAFF);   // CJK 兼容汉字
    }

    /**
     * 统计 Markdown 语法字符（粗略）。
     */
    private static int countMarkdownSyntax(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '#' || ch == '*' || ch == '_' || ch == '`'
                    || ch == '[' || ch == ']' || ch == '(' || ch == ')'
                    || ch == '>' || ch == '|' || ch == '-' || ch == '~') {
                count++;
            }
        }
        return count;
    }

    // ==================== 内部数据结构 ====================

    /**
     * Markdown 段落 — 标题层次分割后的基本单元。
     */
    public record Paragraph(
            String content,
            String headingPath,
            int start,
            int end
    ) {}

    /**
     * 分块 — 向量化与存储的最终单元。
     */
    public static class Chunk {
        private String content;
        private int start;
        private int end;
        private String headingPath;
        private String source;
        private String chunkId;

        public Chunk(String content, int start, int end, String headingPath) {
            this.content = content;
            this.start = start;
            this.end = end;
            this.headingPath = headingPath;
        }

        public String getContent() { return content; }
        public void setContent(String content) { this.content = content; }
        public int getStart() { return start; }
        public int getEnd() { return end; }
        public String getHeadingPath() { return headingPath; }
        public String getSource() { return source; }
        public void setSource(String source) { this.source = source; }
        public String getChunkId() { return chunkId; }
        public void setChunkId(String chunkId) { this.chunkId = chunkId; }

        /**
         * 获取用于显示的摘要。
         */
        public String getPreview(int maxLen) {
            if (content == null) return "";
            String oneLine = content.replace('\n', ' ');
            return oneLine.length() <= maxLen ? oneLine
                    : oneLine.substring(0, maxLen) + "...";
        }

        @Override
        public String toString() {
            return "Chunk{id=" + chunkId + ", path=" + headingPath
                    + ", len=" + (content != null ? content.length() : 0) + "}";
        }
    }
}
