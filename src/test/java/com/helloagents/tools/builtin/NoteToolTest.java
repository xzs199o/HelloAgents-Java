package com.helloagents.tools.builtin;

import com.helloagents.tools.ToolResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * NoteTool 单元测试 — 覆盖 7 个核心操作。
 */
class NoteToolTest {

    @TempDir
    Path tempDir;

    private NoteTool noteTool;

    @BeforeEach
    void setUp() {
        noteTool = new NoteTool(tempDir.toString());
    }

    // ==================== create ====================

    @Test
    void testCreateNote() {
        ToolResponse response = noteTool.run(Map.of(
                "action", "create",
                "title", "项目进展 - 第一阶段",
                "content", "## 完成情况\n已完成数据模型层的重构。",
                "note_type", "task_state",
                "tags", "refactoring, phase1"
        ));

        assertTrue(response.isSuccess(), "创建笔记应返回成功");
        assertTrue(response.getText().contains("✅"), "成功消息应包含✅标记");
        assertTrue(response.getData().containsKey("note_id"), "返回数据应包含 note_id");
        assertTrue(response.getData().containsKey("metadata"), "返回数据应包含 metadata");
    }

    @Test
    void testCreateNoteMissingTitle() {
        ToolResponse response = noteTool.run(Map.of(
                "action", "create",
                "content", "some content"
        ));

        assertFalse(response.isSuccess(), "缺少 title 应返回失败");
    }

    @Test
    void testCreateNoteGeneratesFile() throws IOException {
        noteTool.run(Map.of(
                "action", "create",
                "title", "测试笔记",
                "content", "测试内容",
                "note_type", "general"
        ));

        // 验证笔记文件是否存在
        long mdFileCount = Files.list(tempDir)
                .filter(p -> p.toString().endsWith(".md"))
                .count();
        assertEquals(1, mdFileCount, "应生成一个 .md 文件");

        // 验证索引文件是否存在
        assertTrue(Files.exists(tempDir.resolve("notes_index.json")), "应生成索引文件");
    }

    // ==================== read ====================

    @Test
    void testReadNote() {
        // 先创建
        ToolResponse createResp = noteTool.run(Map.of(
                "action", "create",
                "title", "测试读取",
                "content", "## 标题\n这是笔记正文内容。",
                "note_type", "conclusion"
        ));
        String noteId = (String) createResp.getData().get("note_id");

        // 读取
        ToolResponse response = noteTool.run(Map.of(
                "action", "read",
                "note_id", noteId
        ));

        assertTrue(response.isSuccess());
        assertTrue(response.getText().contains("测试读取"));
        assertTrue(response.getText().contains("这是笔记正文内容"));
    }

    @Test
    void testReadNonExistentNote() {
        ToolResponse response = noteTool.run(Map.of(
                "action", "read",
                "note_id", "nonexistent_id"
        ));

        assertFalse(response.isSuccess());
    }

    // ==================== update ====================

    @Test
    void testUpdateNote() {
        // 创建
        ToolResponse createResp = noteTool.run(Map.of(
                "action", "create",
                "title", "原标题",
                "content", "旧内容",
                "note_type", "task_state"
        ));
        String noteId = (String) createResp.getData().get("note_id");

        // 更新标题和内容
        ToolResponse updateResp = noteTool.run(Map.of(
                "action", "update",
                "note_id", noteId,
                "title", "新标题",
                "content", "新内容"
        ));

        assertTrue(updateResp.isSuccess());

        // 验证更新结果
        ToolResponse readResp = noteTool.run(Map.of(
                "action", "read",
                "note_id", noteId
        ));
        assertTrue(readResp.getText().contains("新标题"));
        assertTrue(readResp.getText().contains("新内容"));
    }

    // ==================== search ====================

    @Test
    void testSearchNotes() {
        // 创建两条笔记
        noteTool.run(Map.of(
                "action", "create",
                "title", "Pandas性能优化",
                "content", "使用category类型减少内存占用",
                "note_type", "conclusion",
                "tags", "pandas, optimization"
        ));
        noteTool.run(Map.of(
                "action", "create",
                "title", "项目部署方案",
                "content", "使用Docker进行容器化部署",
                "note_type", "action",
                "tags", "devops, docker"
        ));

        // 搜索 pandas 相关
        ToolResponse response = noteTool.run(Map.of(
                "action", "search",
                "query", "pandas",
                "limit", 5
        ));

        assertTrue(response.isSuccess());
        assertTrue(response.getText().contains("Pandas性能优化"));
        assertFalse(response.getText().contains("项目部署方案"));
    }

    // ==================== list ====================

    @Test
    void testListNotes() {
        noteTool.run(Map.of(
                "action", "create",
                "title", "笔记A",
                "content", "内容A",
                "note_type", "blocker"
        ));
        noteTool.run(Map.of(
                "action", "create",
                "title", "笔记B",
                "content", "内容B",
                "note_type", "action"
        ));

        // 列出所有
        ToolResponse allResp = noteTool.run(Map.of("action", "list"));
        assertTrue(allResp.isSuccess());
        assertTrue(allResp.getText().contains("笔记A"));
        assertTrue(allResp.getText().contains("笔记B"));

        // 按类型过滤
        ToolResponse filteredResp = noteTool.run(Map.of(
                "action", "list",
                "note_type", "blocker"
        ));
        assertTrue(filteredResp.getText().contains("笔记A"));
        assertFalse(filteredResp.getText().contains("笔记B"));
    }

    // ==================== summary ====================

    @Test
    void testSummary() {
        noteTool.run(Map.of(
                "action", "create",
                "title", "笔记1",
                "content", "内容1",
                "note_type", "task_state"
        ));
        noteTool.run(Map.of(
                "action", "create",
                "title", "笔记2",
                "content", "内容2",
                "note_type", "blocker"
        ));
        noteTool.run(Map.of(
                "action", "create",
                "title", "笔记3",
                "content", "内容3",
                "note_type", "task_state"
        ));

        ToolResponse response = noteTool.run(Map.of("action", "summary"));
        assertTrue(response.isSuccess());
        assertTrue(response.getText().contains("总笔记数: 3"));
        assertTrue(response.getText().contains("task_state"));
        assertTrue(response.getText().contains("blocker"));

        // 验证结构化数据
        Map<String, Object> data = response.getData();
        assertEquals(3, data.get("total_notes"));
        assertTrue(data.containsKey("type_distribution"));
        assertTrue(data.containsKey("recent_notes"));
    }

    // ==================== delete ====================

    @Test
    void testDeleteNote() {
        ToolResponse createResp = noteTool.run(Map.of(
                "action", "create",
                "title", "待删除笔记",
                "content", "将被删除",
                "note_type", "general"
        ));
        String noteId = (String) createResp.getData().get("note_id");

        // 删除
        ToolResponse deleteResp = noteTool.run(Map.of(
                "action", "delete",
                "note_id", noteId
        ));
        assertTrue(deleteResp.isSuccess());
        assertTrue(deleteResp.getText().contains("✅"));

        // 验证已删除
        ToolResponse readResp = noteTool.run(Map.of(
                "action", "read",
                "note_id", noteId
        ));
        assertFalse(readResp.isSuccess());

        // 验证文件已删除
        assertFalse(Files.exists(tempDir.resolve(noteId + ".md")));
    }

    // ==================== YAML 文件格式验证 ====================

    @Test
    void testNoteFileFormat() throws IOException {
        noteTool.run(Map.of(
                "action", "create",
                "title", "格式测试",
                "content", "# 标题\n\n这是**Markdown**正文。",
                "note_type", "reference",
                "tags", "test, format"
        ));

        // 读取第一个 .md 文件
        Path mdFile = Files.list(tempDir)
                .filter(p -> p.toString().endsWith(".md"))
                .findFirst()
                .orElseThrow();

        String content = Files.readString(mdFile);
        assertTrue(content.startsWith("---"), "文件应以 YAML 分隔符开头");
        assertTrue(content.contains("title: 格式测试"), "应包含 YAML 元数据");
        assertTrue(content.contains("type: reference"), "应包含笔记类型");
        assertTrue(content.contains("tags:"), "应包含标签");
        assertTrue(content.contains("**Markdown**"), "应保留 Markdown 格式");
    }

    // ==================== 边界情况 ====================

    @Test
    void testInvalidAction() {
        ToolResponse response = noteTool.run(Map.of("action", "invalid"));
        assertFalse(response.isSuccess());
    }

    @Test
    void testEmptyWorkspace() {
        ToolResponse response = noteTool.run(Map.of("action", "list"));
        assertTrue(response.isSuccess());
        assertTrue(response.getText().contains("0 条"));
    }

    @Test
    void testCreateMultipleNotes() {
        int count = 5;
        for (int i = 0; i < count; i++) {
            noteTool.run(Map.of(
                    "action", "create",
                    "title", "笔记" + i,
                    "content", "内容" + i
            ));
        }

        ToolResponse summaryResp = noteTool.run(Map.of("action", "summary"));
        Map<String, Object> data = summaryResp.getData();
        assertEquals(count, data.get("total_notes"));
    }

    @Test
    void testIndexPersistence() {
        // 创建笔记
        noteTool.run(Map.of(
                "action", "create",
                "title", "持久化测试",
                "content", "验证索引文件",
                "tags", "persistence"
        ));

        // 重建 NoteTool 实例，验证索引能正确加载
        NoteTool newTool = new NoteTool(tempDir.toString());
        ToolResponse summaryResp = newTool.run(Map.of("action", "summary"));
        Map<String, Object> data = summaryResp.getData();
        assertEquals(1, data.get("total_notes"));
    }

    // ==================== 类型过滤 ====================

    @Test
    void testFilterByType() {
        noteTool.run(Map.of(
                "action", "create",
                "title", "阻塞问题",
                "content", "数据库连接超时",
                "note_type", "blocker"
        ));
        noteTool.run(Map.of(
                "action", "create",
                "title", "行动计划",
                "content", "升级数据库驱动",
                "note_type", "action"
        ));

        ToolResponse response = noteTool.run(Map.of(
                "action", "list",
                "note_type", "blocker"
        ));

        assertTrue(response.getText().contains("阻塞问题"));
        assertFalse(response.getText().contains("行动计划"));
    }
}
