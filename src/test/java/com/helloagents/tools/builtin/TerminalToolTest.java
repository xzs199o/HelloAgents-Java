package com.helloagents.tools.builtin;

import com.helloagents.tools.ToolResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * TerminalTool 单元测试 — 覆盖安全机制、命令执行、cd 导航。
 */
class TerminalToolTest {

    @TempDir
    Path tempDir;

    private TerminalTool terminalTool;

    @BeforeEach
    void setUp() throws IOException {
        // 创建测试文件结构
        Files.createDirectories(tempDir.resolve("src/main"));
        Files.createDirectories(tempDir.resolve("src/test"));
        Files.createDirectories(tempDir.resolve("data"));
        Files.writeString(tempDir.resolve("README.md"), "# Test Project\nThis is a test.");
        Files.writeString(tempDir.resolve("src/main/App.java"), "public class App {}");
        Files.writeString(tempDir.resolve("data/sales.csv"),
                "date,product,quantity,revenue\n2024-01-01,A,150,4500\n2024-01-02,B,200,8000");

        terminalTool = new TerminalTool(tempDir.toString(), 10, 1024 * 1024, true);
    }

    // ==================== 命令白名单 ====================

    @Test
    void testAllowedCommand() {
        ToolResponse response = terminalTool.run(Map.of("command", "ls"));
        assertTrue(response.isSuccess());
    }

    @Test
    void testDisallowedCommand() {
        ToolResponse response = terminalTool.run(Map.of("command", "rm -rf /"));
        assertFalse(response.isSuccess());
        assertTrue(response.getText().contains("不允许的命令"));
    }

    @Test
    void testDisallowedCommandWrite() {
        ToolResponse response = terminalTool.run(Map.of("command", "touch test.txt"));
        assertFalse(response.isSuccess());
    }

    // ==================== 文件查看 ====================

    @Test
    void testCatFile() {
        ToolResponse response = terminalTool.run(Map.of("command", "cat README.md"));
        assertTrue(response.isSuccess());
        assertTrue(response.getText().contains("Test Project"));
    }

    @Test
    void testHeadFile() {
        ToolResponse response = terminalTool.run(Map.of("command", "head -n 2 data/sales.csv"));
        assertTrue(response.isSuccess());
        assertTrue(response.getText().contains("date,product"));
        assertTrue(response.getText().contains("2024-01-01"));
    }

    @Test
    void testTailFile() {
        ToolResponse response = terminalTool.run(Map.of("command", "tail -n 1 data/sales.csv"));
        assertTrue(response.isSuccess());
        assertTrue(response.getText().contains("2024-01-02"));
    }

    // ==================== 文件搜索 ====================

    @Test
    void testGrep() {
        ToolResponse response = terminalTool.run(Map.of("command", "grep -r 'App' ."));
        assertTrue(response.isSuccess());
        assertTrue(response.getText().contains("App.java"));
    }

    @Test
    void testFind() {
        ToolResponse response = terminalTool.run(Map.of("command", "find . -name '*.java'"));
        assertTrue(response.isSuccess());
        assertTrue(response.getText().contains("App.java"));
    }

    // ==================== 文本处理 ====================

    @Test
    void testWc() {
        ToolResponse response = terminalTool.run(Map.of("command", "wc -l data/sales.csv"));
        assertTrue(response.isSuccess());
        assertTrue(response.getText().contains("2") || response.getText().contains("3"));
    }

    @Test
    void testSortAndUniq() {
        ToolResponse response = terminalTool.run(Map.of(
                "command", "tail -n +2 data/sales.csv | cut -d',' -f2 | sort | uniq -c"
        ));
        assertTrue(response.isSuccess());
    }

    // ==================== 目录操作 ====================

    @Test
    void testPwd() {
        ToolResponse response = terminalTool.run(Map.of("command", "pwd"));
        assertTrue(response.isSuccess());
        assertTrue(response.getText().contains(tempDir.toString()));
    }

    @Test
    void testCd() {
        ToolResponse response = terminalTool.run(Map.of("command", "cd src"));
        assertTrue(response.isSuccess());
        assertTrue(response.getText().contains("src"));
        assertEquals(tempDir.resolve("src"), terminalTool.getCurrentDir());
    }

    @Test
    void testCdAndThenLs() {
        terminalTool.run(Map.of("command", "cd src"));
        ToolResponse response = terminalTool.run(Map.of("command", "ls"));
        assertTrue(response.isSuccess());
        assertTrue(response.getText().contains("main") || response.getText().contains("test"));
    }

    @Test
    void testCdToParent() {
        terminalTool.run(Map.of("command", "cd src/main"));
        ToolResponse response = terminalTool.run(Map.of("command", "cd .."));
        assertTrue(response.isSuccess());
        assertEquals(tempDir.resolve("src"), terminalTool.getCurrentDir());
    }

    @Test
    void testCdToNonExistentDir() {
        ToolResponse response = terminalTool.run(Map.of("command", "cd nonexistent"));
        assertFalse(response.isSuccess());
    }

    // ==================== 沙箱检查 ====================

    @Test
    void testAccessOutsideWorkspaceByAbsolutePath() {
        ToolResponse response = terminalTool.run(Map.of("command", "cat /etc/passwd"));
        assertFalse(response.isSuccess());
        assertTrue(response.getText().contains("不允许访问"));
    }

    @Test
    void testAccessOutsideWorkspaceByDotDot() {
        // 进入深层子目录后尝试逃逸
        terminalTool.run(Map.of("command", "cd src/main"));
        ToolResponse response = terminalTool.run(Map.of("command", "cat ../../../../etc/passwd"));
        assertFalse(response.isSuccess());
    }

    // ==================== 空命令 ====================

    @Test
    void testEmptyCommand() {
        ToolResponse response = terminalTool.run(Map.of("command", ""));
        assertFalse(response.isSuccess());
    }

    @Test
    void testMissingCommand() {
        ToolResponse response = terminalTool.run(Map.of());
        assertFalse(response.isSuccess());
    }

    // ==================== 目录状态追踪 ====================

    @Test
    void testDirectoryStateAfterMultipleCd() {
        terminalTool.run(Map.of("command", "cd src"));
        assertEquals(tempDir.resolve("src"), terminalTool.getCurrentDir());

        terminalTool.run(Map.of("command", "cd main"));
        assertEquals(tempDir.resolve("src/main"), terminalTool.getCurrentDir());

        terminalTool.run(Map.of("command", "cd .."));
        assertEquals(tempDir.resolve("src"), terminalTool.getCurrentDir());

        terminalTool.run(Map.of("command", "cd ~"));
        assertEquals(tempDir, terminalTool.getCurrentDir());
    }

    // ==================== 文件信息命令 ====================

    @Test
    void testFileCommand() {
        ToolResponse response = terminalTool.run(Map.of("command", "file README.md"));
        assertTrue(response.isSuccess());
    }

    @Test
    void testStatCommand() {
        ToolResponse response = terminalTool.run(Map.of("command", "stat README.md"));
        assertTrue(response.isSuccess());
    }

    @Test
    void testDuCommand() {
        ToolResponse response = terminalTool.run(Map.of("command", "du -h ."));
        assertTrue(response.isSuccess());
    }

    // ==================== which/whereis ====================

    @Test
    void testWhich() {
        ToolResponse response = terminalTool.run(Map.of("command", "which ls"));
        assertTrue(response.isSuccess());
    }
}
