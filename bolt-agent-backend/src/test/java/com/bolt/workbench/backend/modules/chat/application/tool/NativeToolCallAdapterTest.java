package com.bolt.workbench.backend.modules.chat.application.tool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.contract.dto.stream.ProjectActionEventDto;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionStreamEventMapper;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * T07 第三阶段第一环 focused test：验证 NativeToolCallAdapter 在各 tool-call 路径上的行为。
 * 覆盖：write_file 成功三事件、路径 / 内容 / 命令 / arguments / 未知工具拒绝路径。
 */
class NativeToolCallAdapterTest {

    private final ProjectActionValidator validator = new ProjectActionValidator();
    private final ProjectActionStreamEventMapper eventMapper = new ProjectActionStreamEventMapper();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final NativeToolCallAdapter adapter = new NativeToolCallAdapter(validator, eventMapper, objectMapper);

    /**
     * 正常 project_write_file 参数 → file.open / file.delta / file.close，sequence 单调递增。
     */
    @Test
    void shouldEmitFileEventsForValidWriteFile() {
        String json = "{\"filePath\":\"src/App.tsx\",\"content\":\"hello\\nworld\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 5, "project_write_file", json);

        assertEquals(3, events.size());
        assertEquals("file.open", events.get(0).getEvent());
        assertEquals("file.delta", events.get(1).getEvent());
        assertEquals("file.close", events.get(2).getEvent());
        assertEquals(5, events.get(0).getSequence());
        assertEquals(6, events.get(1).getSequence());
        assertEquals(7, events.get(2).getSequence());
        assertEquals("src/App.tsx", events.get(0).getPayload().get("filePath"));
        assertEquals("hello\nworld", events.get(1).getPayload().get("contentDelta"));
        long expectedBytes = "hello\nworld".getBytes(StandardCharsets.UTF_8).length;
        assertEquals(expectedBytes, events.get(2).getPayload().get("byteLength"));
        // sha256 未提供时不应出现在 payload 中
        assertTrue(!events.get(2).getPayload().containsKey("sha256"));
    }

    /**
     * 空 content 不产生 file.delta，避免前端收到空增量。
     */
    @Test
    void shouldOmitDeltaWhenContentIsEmpty() {
        String json = "{\"filePath\":\"docs/empty.md\",\"content\":\"\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_write_file", json);

        assertEquals(2, events.size());
        assertEquals("file.open", events.get(0).getEvent());
        assertEquals("file.close", events.get(1).getEvent());
        assertEquals(0L, ((Number) events.get(1).getPayload().get("byteLength")).longValue());
    }

    /**
     * 缺 filePath → 仅一个 action.error，不得下发文件动作。
     */
    @Test
    void shouldRejectWriteFileMissingFilePath() {
        String json = "{\"content\":\"hi\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_write_file", json);

        assertEquals(1, events.size());
        assertEquals("action.error", events.get(0).getEvent());
        assertEquals(ProjectActionValidator.CODE_MISSING_FILE_PATH,
                events.get(0).getPayload().get("code"));
    }

    /**
     * 绝对路径 → PATH_ABSOLUTE 拒绝，仅产出 action.error。
     */
    @Test
    void shouldRejectWriteFileAbsolutePath() {
        String json = "{\"filePath\":\"/etc/passwd\",\"content\":\"x\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 9, "project_write_file", json);

        assertEquals(1, events.size());
        assertEquals("action.error", events.get(0).getEvent());
        assertEquals(ProjectActionValidator.CODE_PATH_ABSOLUTE,
                events.get(0).getPayload().get("code"));
        assertEquals(9, events.get(0).getSequence());
    }

    /**
     * 包含 NUL 的“伪二进制”内容 → BINARY_NOT_ALLOWED。
     */
    @Test
    void shouldRejectWriteFileBinaryContent() {
        String json = "{\"filePath\":\"src/bin.txt\",\"content\":\"ok\\u0000bad\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_write_file", json);

        assertEquals(1, events.size());
        assertEquals(ProjectActionValidator.CODE_BINARY_NOT_ALLOWED,
                events.get(0).getPayload().get("code"));
    }

    /**
     * 缺 content → TOOL_ARGUMENTS_INVALID，native write 必须提供完整文件内容。
     */
    @Test
    void shouldRejectWriteFileMissingContent() {
        String json = "{\"filePath\":\"src/App.tsx\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_write_file", json);

        assertEquals(1, events.size());
        assertEquals(ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                events.get(0).getPayload().get("code"));
    }

    /**
     * 正常 project_run_command 参数 → 单个 shell.action，requiresApproval=true。
     */
    @Test
    void shouldEmitShellActionForValidRunCommand() {
        String json = "{\"command\":\"npm install\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 3, "project_run_command", json);

        assertEquals(1, events.size());
        ProjectActionEventDto event = events.get(0);
        assertEquals("shell.action", event.getEvent());
        assertEquals("npm install", event.getPayload().get("command"));
        assertEquals(true, event.getPayload().get("requiresApproval"));
        assertCommandPayload(event, "npm install", "npm install", "npm install", "/home/project");
        assertEquals(3, event.getSequence());
    }

    /**
     * 默认无 inline cd 时固定执行根为 /home/project，并输出稳定归一化字段。
     */
    @Test
    void shouldUseDefaultProjectRootForRunCommandWithoutInlineCd() {
        String json = "{\"command\":\"pwd\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_run_command", json);

        assertEquals(1, events.size());
        assertEquals("shell.action", events.get(0).getEvent());
        assertCommandPayload(events.get(0), "pwd", "pwd", "pwd", "/home/project");
    }

    /**
     * legacy /project 根目录 inline cd 被剥离，不再原样下发到 shell.action。
     */
    @Test
    void shouldNormalizeLegacyProjectRootInlineCd() {
        String json = "{\"command\":\"cd /project && pwd\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_run_command", json);

        assertEquals(1, events.size());
        assertCommandPayload(events.get(0), "cd /project && pwd", "pwd", "pwd", "/home/project");
    }

    /**
     * legacy /project 根目录的分号形式同样被剥离。
     */
    @Test
    void shouldNormalizeLegacyProjectRootSemicolonInlineCd() {
        String json = "{\"command\":\"cd /project; pwd\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_run_command", json);

        assertEquals(1, events.size());
        assertCommandPayload(events.get(0), "cd /project; pwd", "pwd", "pwd", "/home/project");
    }

    /**
     * legacy /project 子目录归一到 /home/project 子目录，事件命令只保留 root-relative cd。
     */
    @Test
    void shouldNormalizeLegacyProjectSubdirInlineCd() {
        String json = "{\"command\":\"cd /project/app && npm install\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_run_command", json);

        assertEquals(1, events.size());
        assertCommandPayload(events.get(0),
                "cd /project/app && npm install",
                "npm install",
                "cd app && npm install",
                "/home/project/app");
    }

    /**
     * canonical /home/project 根目录 inline cd 同样剥离。
     */
    @Test
    void shouldNormalizeCanonicalProjectRootInlineCd() {
        String json = "{\"command\":\"cd /home/project && pwd\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_run_command", json);

        assertEquals(1, events.size());
        assertCommandPayload(events.get(0), "cd /home/project && pwd", "pwd", "pwd", "/home/project");
    }

    /**
     * canonical /home/project 子目录归一到 root-relative commandForEvent。
     */
    @Test
    void shouldNormalizeCanonicalProjectSubdirInlineCd() {
        String json = "{\"command\":\"cd /home/project/app && npm install\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_run_command", json);

        assertEquals(1, events.size());
        assertCommandPayload(events.get(0),
                "cd /home/project/app && npm install",
                "npm install",
                "cd app && npm install",
                "/home/project/app");
    }

    /**
     * 相对目录 inline cd 归一到 /home/project 下的有效目录。
     */
    @Test
    void shouldNormalizeRelativeInlineCd() {
        String json = "{\"command\":\"cd app && npm test\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_run_command", json);

        assertEquals(1, events.size());
        assertCommandPayload(events.get(0),
                "cd app && npm test",
                "npm test",
                "cd app && npm test",
                "/home/project/app");
    }

    /**
     * cd . 归一为项目根目录，并剥离 inline cd。
     */
    @Test
    void shouldNormalizeDotInlineCd() {
        String json = "{\"command\":\"cd .; pwd\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_run_command", json);

        assertEquals(1, events.size());
        assertCommandPayload(events.get(0), "cd .; pwd", "pwd", "pwd", "/home/project");
    }

    /**
     * 起始 cd 归一化后没有命令正文时必须拒绝。
     */
    @Test
    void shouldRejectCommandEmptyAfterInlineCdNormalization() {
        String json = "{\"command\":\"cd /project &&   \"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_run_command", json);

        assertEquals(1, events.size());
        assertEquals("action.error", events.get(0).getEvent());
        assertEquals(NativeToolCallAdapter.CODE_COMMAND_EMPTY_AFTER_NORMALIZATION,
                events.get(0).getPayload().get("code"));
    }

    /**
     * /tmp 等非项目绝对路径作为起始 cd 目标必须拒绝。
     */
    @Test
    void shouldRejectTmpInlineCd() {
        String json = "{\"command\":\"cd /tmp && npm install\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_run_command", json);

        assertEquals(1, events.size());
        assertEquals("action.error", events.get(0).getEvent());
        assertEquals(NativeToolCallAdapter.CODE_COMMAND_CWD_ABSOLUTE_FORBIDDEN,
                events.get(0).getPayload().get("code"));
    }

    /**
     * ~ 作为起始 cd 目标必须拒绝。
     */
    @Test
    void shouldRejectTildeInlineCd() {
        String json = "{\"command\":\"cd ~ && npm install\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_run_command", json);

        assertEquals(1, events.size());
        assertEquals("action.error", events.get(0).getEvent());
        assertEquals(NativeToolCallAdapter.CODE_COMMAND_CWD_INVALID,
                events.get(0).getPayload().get("code"));
    }

    /**
     * 起始 cd 中任意 .. segment 都拒绝，避免越界目录。
     */
    @Test
    void shouldRejectTraversalInlineCd() {
        String json = "{\"command\":\"cd ../x && npm install\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_run_command", json);

        assertEquals(1, events.size());
        assertEquals("action.error", events.get(0).getEvent());
        assertEquals(NativeToolCallAdapter.CODE_COMMAND_CWD_TRAVERSAL,
                events.get(0).getPayload().get("code"));
    }

    /**
     * Windows drive prefix 作为起始 cd 目标必须拒绝。
     */
    @Test
    void shouldRejectWindowsDriveInlineCd() {
        String json = "{\"command\":\"cd C:\\\\x && npm install\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_run_command", json);

        assertEquals(1, events.size());
        assertEquals("action.error", events.get(0).getEvent());
        assertEquals(NativeToolCallAdapter.CODE_COMMAND_CWD_INVALID,
                events.get(0).getPayload().get("code"));
    }

    /**
     * 起始 cd 目标包含 NUL / 控制字符必须拒绝。
     */
    @Test
    void shouldRejectControlCharacterInlineCd() {
        String json = "{\"command\":\"cd app\\" + "u0000x && npm install\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_run_command", json);

        assertEquals(1, events.size());
        assertEquals("action.error", events.get(0).getEvent());
        assertEquals(NativeToolCallAdapter.CODE_COMMAND_CWD_INVALID,
                events.get(0).getPayload().get("code"));
    }

    /**
     * 引号内出现 cd /project 不属于起始 inline cd，应保持命令正文不变。
     */
    @Test
    void shouldKeepQuotedInlineCdTextUnchanged() {
        String json = "{\"command\":\"printf 'cd /project && pwd'\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_run_command", json);

        assertEquals(1, events.size());
        assertCommandPayload(events.get(0),
                "printf 'cd /project && pwd'",
                "printf 'cd /project && pwd'",
                "printf 'cd /project && pwd'",
                "/home/project");
    }

    /**
     * 高风险命令 → COMMAND_HIGH_RISK，仅产出 action.error。
     */
    @Test
    void shouldRejectRunCommandHighRisk() {
        String json = "{\"command\":\"rm -rf /\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_run_command", json);

        assertEquals(1, events.size());
        assertEquals("action.error", events.get(0).getEvent());
        assertEquals(ProjectActionValidator.CODE_COMMAND_HIGH_RISK,
                events.get(0).getPayload().get("code"));
    }

    /**
     * 空/缺 command → COMMAND_EMPTY，不会错误产出 shell.action。
     */
    @Test
    void shouldRejectRunCommandMissingCommand() {
        String json = "{}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_run_command", json);

        assertEquals(1, events.size());
        assertEquals(ProjectActionValidator.CODE_COMMAND_EMPTY,
                events.get(0).getPayload().get("code"));
    }

    /**
     * 未知 toolName → UNSUPPORTED_ACTION_TYPE，不得错误产生 file/shell 事件。
     */
    @Test
    void shouldRejectUnknownToolName() {
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 2, "project_unknown_tool", "{}");

        assertEquals(1, events.size());
        assertEquals("action.error", events.get(0).getEvent());
        assertEquals(ProjectActionValidator.CODE_UNSUPPORTED_ACTION_TYPE,
                events.get(0).getPayload().get("code"));
    }

    /**
     * 非法 JSON arguments → TOOL_ARGUMENTS_INVALID，message 不带原文。
     */
    @Test
    void shouldRejectInvalidJsonArguments() {
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 4, "project_write_file", "{not-json");

        assertEquals(1, events.size());
        assertEquals("action.error", events.get(0).getEvent());
        assertEquals(ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                events.get(0).getPayload().get("code"));
        assertNotNull(events.get(0).getPayload().get("message"));
    }

    /**
     * arguments 为数组而非对象 → TOOL_ARGUMENTS_INVALID。
     */
    @Test
    void shouldRejectNonObjectArguments() {
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_run_command", "[\"ls\"]");

        assertEquals(1, events.size());
        assertEquals(ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                events.get(0).getPayload().get("code"));
    }

    private void assertCommandPayload(
            ProjectActionEventDto event,
            String originalCommand,
            String normalizedCommand,
            String commandForEvent,
            String effectiveCwd) {
        assertEquals(commandForEvent, event.getPayload().get("command"));
        assertEquals(originalCommand, event.getPayload().get("originalCommand"));
        assertEquals(normalizedCommand, event.getPayload().get("normalizedCommand"));
        assertEquals(commandForEvent, event.getPayload().get("commandForEvent"));
        assertEquals(effectiveCwd, event.getPayload().get("effectiveCwd"));
    }
}
