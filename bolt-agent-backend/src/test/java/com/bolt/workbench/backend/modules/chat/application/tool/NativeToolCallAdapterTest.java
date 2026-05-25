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
        String json = "{\"schemaVersion\":\"project-action.v1\",\"filePath\":\"src/App.tsx\",\"operation\":\"write\",\"content\":\"hello\\nworld\"}";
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
        assertEquals("write", events.get(0).getPayload().get("operation"));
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
        String json = "{\"schemaVersion\":\"project-action.v1\",\"filePath\":\"docs/empty.md\",\"operation\":\"write\",\"content\":\"\"}";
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
        String json = "{\"schemaVersion\":\"project-action.v1\",\"operation\":\"write\",\"content\":\"hi\"}";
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
        String json = "{\"schemaVersion\":\"project-action.v1\",\"filePath\":\"/etc/passwd\",\"operation\":\"write\",\"content\":\"x\"}";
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
        String json = "{\"schemaVersion\":\"project-action.v1\",\"filePath\":\"src/bin.txt\",\"operation\":\"write\",\"content\":\"ok\\u0000bad\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_write_file", json);

        assertEquals(1, events.size());
        assertEquals(ProjectActionValidator.CODE_BINARY_NOT_ALLOWED,
                events.get(0).getPayload().get("code"));
    }

    /**
     * 缺 schemaVersion → TOOL_ARGUMENTS_INVALID，不允许绕过冻结 schema。
     */
    @Test
    void shouldRejectWriteFileMissingSchemaVersion() {
        String json = "{\"filePath\":\"src/App.tsx\",\"operation\":\"write\",\"content\":\"x\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_write_file", json);

        assertEquals(1, events.size());
        assertEquals(ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                events.get(0).getPayload().get("code"));
    }

    /**
     * operation 非 write → TOOL_ARGUMENTS_INVALID，第一阶段不支持 append/patch。
     */
    @Test
    void shouldRejectWriteFileUnsupportedOperation() {
        String json = "{\"schemaVersion\":\"project-action.v1\",\"filePath\":\"src/App.tsx\",\"operation\":\"append\",\"content\":\"x\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 1, "project_write_file", json);

        assertEquals(1, events.size());
        assertEquals(ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                events.get(0).getPayload().get("code"));
    }

    /**
     * 缺 content → TOOL_ARGUMENTS_INVALID，native write 必须提供完整文件内容。
     */
    @Test
    void shouldRejectWriteFileMissingContent() {
        String json = "{\"schemaVersion\":\"project-action.v1\",\"filePath\":\"src/App.tsx\",\"operation\":\"write\"}";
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
        String json = "{\"schemaVersion\":\"project-action.v1\",\"command\":\"npm install\"}";
        List<ProjectActionEventDto> events = adapter.convert(
                "trace-1", "run-1", "art-1", "act-1", 3, "project_run_command", json);

        assertEquals(1, events.size());
        ProjectActionEventDto event = events.get(0);
        assertEquals("shell.action", event.getEvent());
        assertEquals("npm install", event.getPayload().get("command"));
        assertEquals(true, event.getPayload().get("requiresApproval"));
        assertEquals(3, event.getSequence());
    }

    /**
     * 高风险命令 → COMMAND_HIGH_RISK，仅产出 action.error。
     */
    @Test
    void shouldRejectRunCommandHighRisk() {
        String json = "{\"schemaVersion\":\"project-action.v1\",\"command\":\"rm -rf /\"}";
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
        String json = "{\"schemaVersion\":\"project-action.v1\"}";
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
}
