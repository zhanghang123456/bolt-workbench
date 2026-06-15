package com.bolt.workbench.backend.modules.chat.application.projectaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.chat.application.tool.ToolCallFailureResult;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEventType;
import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProjectActionV2EmitterTest {

    private final ProjectActionV2Emitter emitter = new ProjectActionV2Emitter(
            new ProjectActionValidator(),
            new ProjectActionIncrementalJsonParser(new ObjectMapper()));

    /**
     * 完整 JSON 到达 arguments delta 阶段即关闭文件；最终 completed 只做幂等收口。
     */
    @Test
    void shouldEmitIncrementalWriteFileEventsWithHashOnClose() {
        ProjectActionV2Emitter.Session session = emitter.openSession("trace-t06", "run-t06");
        List<ChatStreamEvent> events = new ArrayList<>();

        events.addAll(session.onArgumentsDelta(argumentsDelta("call-1",
                "{\"filePath\":\"src/App.tsx\",\"content\":\"hel")));
        events.addAll(session.onArgumentsDelta(argumentsDelta("call-1", "lo\"}")));
        List<ChatStreamEvent> completedEvents = session.onToolCallCompleted(
                completed("call-1", ProjectActionToolDescriptors.PROJECT_WRITE_FILE));

        assertEquals(List.of(
                ChatStreamEventType.PROJECT_ACTION_ARTIFACT_OPENED,
                ChatStreamEventType.PROJECT_ACTION_FILE_OPENED,
                ChatStreamEventType.PROJECT_ACTION_FILE_DELTA,
                ChatStreamEventType.PROJECT_ACTION_FILE_DELTA,
                ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED),
                events.stream().map(ChatStreamEvent::getType).toList());
        assertEquals("src/App.tsx", events.get(1).getData().get("normalizedFilePath"));
        assertEquals("hel", events.get(2).getData().get("delta"));
        assertEquals("lo", events.get(3).getData().get("delta"));
        assertEquals(5, events.get(4).getData().get("byteLength"));
        assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
                events.get(4).getData().get("sha256"));
        assertTrue(completedEvents.isEmpty());
        assertTrue(events.stream().noneMatch(event -> String.valueOf(event.getData()).contains("argumentsDelta")));
    }

    /**
     * 不完整 JSON 只发安全 content prefix，不得提前关闭文件。
     */
    @Test
    void shouldNotCloseUntilWriteFileJsonIsComplete() {
        ProjectActionV2Emitter.Session session = emitter.openSession("trace-incomplete", "run-incomplete");

        List<ChatStreamEvent> events = session.onArgumentsDelta(argumentsDelta("call-incomplete",
                "{\"filePath\":\"src/App.tsx\",\"content\":\"hel"));

        assertEquals(List.of(
                ChatStreamEventType.PROJECT_ACTION_ARTIFACT_OPENED,
                ChatStreamEventType.PROJECT_ACTION_FILE_OPENED,
                ChatStreamEventType.PROJECT_ACTION_FILE_DELTA),
                events.stream().map(ChatStreamEvent::getType).toList());
        assertTrue(events.stream().noneMatch(event -> event.getType() == ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED));
    }

    /**
     * 多文件 tool calls 即使按 provider delta 交错到达，也必须先关闭前一文件再打开下一文件。
     */
    @Test
    void shouldSerializeInterleavedWriteFileLifecycles() {
        ProjectActionV2Emitter.Session session = emitter.openSession("trace-serial", "run-serial");
        List<ChatStreamEvent> events = new ArrayList<>();

        events.addAll(session.onArgumentsDelta(argumentsDelta("call-a",
                "{\"filePath\":\"src/A.ts\",\"content\":\"A")));
        events.addAll(session.onArgumentsDelta(argumentsDelta("call-b",
                "{\"filePath\":\"src/B.ts\",\"content\":\"B")));
        events.addAll(session.onArgumentsDelta(argumentsDelta("call-a", "1\"}")));
        events.addAll(session.onToolCallCompleted(completed("call-a", ProjectActionToolDescriptors.PROJECT_WRITE_FILE)));
        events.addAll(session.onArgumentsDelta(argumentsDelta("call-b", "2\"}")));
        events.addAll(session.onToolCallCompleted(completed("call-b", ProjectActionToolDescriptors.PROJECT_WRITE_FILE)));

        List<ChatStreamEventType> fileLifecycle = events.stream()
                .map(ChatStreamEvent::getType)
                .filter(type -> type == ChatStreamEventType.PROJECT_ACTION_FILE_OPENED
                        || type == ChatStreamEventType.PROJECT_ACTION_FILE_DELTA
                        || type == ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED)
                .toList();

        assertEquals(List.of(
                ChatStreamEventType.PROJECT_ACTION_FILE_OPENED,
                ChatStreamEventType.PROJECT_ACTION_FILE_DELTA,
                ChatStreamEventType.PROJECT_ACTION_FILE_DELTA,
                ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED,
                ChatStreamEventType.PROJECT_ACTION_FILE_OPENED,
                ChatStreamEventType.PROJECT_ACTION_FILE_DELTA,
                ChatStreamEventType.PROJECT_ACTION_FILE_DELTA,
                ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED), fileLifecycle);
        assertEquals("src/A.ts", events.stream()
                .filter(event -> event.getType() == ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED)
                .findFirst()
                .orElseThrow()
                .getData()
                .get("normalizedFilePath"));
        assertEquals("src/B.ts", events.stream()
                .filter(event -> event.getType() == ChatStreamEventType.PROJECT_ACTION_FILE_OPENED)
                .skip(1)
                .findFirst()
                .orElseThrow()
                .getData()
                .get("normalizedFilePath"));
    }

    /**
     * 已 early close 的 tool call 后续 delta 会被忽略，避免污染已发出的文件内容。
     */
    @Test
    void shouldIgnoreArgumentsDeltaAfterEarlyCloseWithoutDuplicateClose() {
        ProjectActionV2Emitter.Session session = emitter.openSession("trace-late", "run-late");
        List<ChatStreamEvent> events = new ArrayList<>();

        events.addAll(session.onArgumentsDelta(argumentsDelta("call-late",
                "{\"filePath\":\"src/App.tsx\",\"content\":\"ok\"}")));
        events.addAll(session.onArgumentsDelta(argumentsDelta("call-late", "polluted")));
        events.addAll(session.onToolCallCompleted(completed("call-late", ProjectActionToolDescriptors.PROJECT_WRITE_FILE)));

        assertEquals(1L, events.stream()
                .filter(event -> event.getType() == ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED)
                .count());
        ChatStreamEvent closed = events.stream()
                .filter(event -> event.getType() == ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED)
                .findFirst()
                .orElseThrow();
        assertEquals(2, closed.getData().get("byteLength"));
    }

    /**
     * T06：非法路径在元数据阶段即拒绝，不能输出 file.opened 或后续不完整内容。
     */
    @Test
    void shouldRejectIllegalPathBeforeFileOpened() {
        ProjectActionV2Emitter.Session session = emitter.openSession("trace-invalid", "run-invalid");
        List<ChatStreamEvent> events = session.onArgumentsDelta(argumentsDelta("call-bad",
                "{\"filePath\":\"../secret.txt\",\"content\":\"x"));

        assertEquals(List.of(ChatStreamEventType.PROJECT_ACTION_ACTION_ERROR),
                events.stream().map(ChatStreamEvent::getType).toList());
        ToolCallFailureResult failure = session.takeLastFailure().orElseThrow();
        assertEquals(ProjectActionValidator.CODE_PATH_TRAVERSAL, failure.getErrorCode());
        assertTrue(failure.shouldAutoToolResult());
    }

    /**
     * 完整 JSON 中的非法文本内容必须经 validator 拒绝，不能输出 file.closed。
     */
    @Test
    void shouldRejectInvalidFileContentBeforeClose() {
        ProjectActionV2Emitter.Session session = emitter.openSession("trace-binary", "run-binary");
        List<ChatStreamEvent> events = session.onArgumentsDelta(argumentsDelta("call-binary",
                "{\"filePath\":\"src/App.tsx\",\"content\":\"bad\\u0000content\"}"));

        assertEquals(List.of(
                ChatStreamEventType.PROJECT_ACTION_ARTIFACT_OPENED,
                ChatStreamEventType.PROJECT_ACTION_FILE_OPENED,
                ChatStreamEventType.PROJECT_ACTION_ACTION_ERROR),
                events.stream().map(ChatStreamEvent::getType).toList());
        ToolCallFailureResult failure = session.takeLastFailure().orElseThrow();
        assertEquals(ProjectActionValidator.CODE_BINARY_NOT_ALLOWED, failure.getErrorCode());
        assertTrue(failure.shouldAutoToolResult());
    }

    /**
     * 当前 active 文件失败后必须释放串行锁，避免后续文件被卡死在无事件的 waiting_observation。
     */
    @Test
    void shouldReleaseActiveFileAfterFailureSoNextFileCanProceed() {
        ProjectActionV2Emitter.Session session = emitter.openSession("trace-release", "run-release");

        List<ChatStreamEvent> failedEvents = session.onArgumentsDelta(argumentsDelta("call-failed",
                "{\"filePath\":\"src/A.ts\",\"content\":\"bad\\u0000content\"}"));
        List<ChatStreamEvent> nextFileEvents = session.onArgumentsDelta(argumentsDelta("call-next",
                "{\"filePath\":\"src/B.ts\",\"content\":\"ok\"}"));
        List<ChatStreamEvent> completedEvents = session.onToolCallCompleted(
                completed("call-next", ProjectActionToolDescriptors.PROJECT_WRITE_FILE));

        assertEquals(List.of(
                ChatStreamEventType.PROJECT_ACTION_ARTIFACT_OPENED,
                ChatStreamEventType.PROJECT_ACTION_FILE_OPENED,
                ChatStreamEventType.PROJECT_ACTION_ACTION_ERROR),
                failedEvents.stream().map(ChatStreamEvent::getType).toList());
        assertEquals(List.of(
                ChatStreamEventType.PROJECT_ACTION_FILE_OPENED,
                ChatStreamEventType.PROJECT_ACTION_FILE_DELTA,
                ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED),
                nextFileEvents.stream().map(ChatStreamEvent::getType).toList());
        assertTrue(completedEvents.isEmpty());
        assertEquals("src/B.ts", nextFileEvents.get(0).getData().get("normalizedFilePath"));
        assertEquals("ok", nextFileEvents.get(1).getData().get("delta"));
    }

    /**
     * completed 阶段缺 content 时也应转成结构化失败结果，供 ReAct 自动回灌 observation。
     */
    @Test
    void shouldExposeStructuredFailureForMissingWriteFileContent() {
        ProjectActionV2Emitter.Session session = emitter.openSession("trace-schema", "run-schema");

        session.onArgumentsDelta(argumentsDelta("call-schema", "{\"filePath\":\"src/App.tsx\"}"));
        List<ChatStreamEvent> events = session.onToolCallCompleted(
                completed("call-schema", ProjectActionToolDescriptors.PROJECT_WRITE_FILE));

        assertEquals(List.of(ChatStreamEventType.PROJECT_ACTION_ACTION_ERROR),
                events.stream().map(ChatStreamEvent::getType).toList());
        ToolCallFailureResult failure = session.takeLastFailure().orElseThrow();
        assertEquals(ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID, failure.getErrorCode());
        assertEquals("project_write_file", failure.getToolName());
        assertTrue(failure.shouldAutoToolResult());
        assertFalse(session.takeLastFailure().isPresent());
    }

    /**
     * T06：run_command 完成后应输出 command.requested，并携带审批与风险字段。
     */
    @Test
    void shouldEmitCommandRequestedWithRiskFields() {
        ProjectActionV2Emitter.Session session = emitter.openSession("trace-cmd", "run-cmd");

        List<ChatStreamEvent> events = new ArrayList<>();
        events.addAll(session.onArgumentsDelta(LlmStreamEvent.builder()
                .type(LlmStreamEvent.Type.TOOL_CALL_ARGUMENTS_DELTA)
                .toolCallId("call-cmd")
                .toolName(ProjectActionToolDescriptors.PROJECT_RUN_COMMAND)
                .argumentsDelta("{\"command\":\"npm test\"}")
                .build()));
        events.addAll(session.onToolCallCompleted(completed("call-cmd", ProjectActionToolDescriptors.PROJECT_RUN_COMMAND)));

        assertEquals(ChatStreamEventType.PROJECT_ACTION_ARTIFACT_OPENED, events.get(0).getType());
        assertEquals(ChatStreamEventType.PROJECT_ACTION_COMMAND_REQUESTED, events.get(1).getType());
        assertEquals("npm test", events.get(1).getData().get("command"));
        assertEquals(true, events.get(1).getData().get("requiresApproval"));
        assertEquals("medium", events.get(1).getData().get("riskLevel"));
    }

    private LlmStreamEvent argumentsDelta(String toolCallId, String delta) {
        return LlmStreamEvent.builder()
                .type(LlmStreamEvent.Type.TOOL_CALL_ARGUMENTS_DELTA)
                .toolCallId(toolCallId)
                .toolName(ProjectActionToolDescriptors.PROJECT_WRITE_FILE)
                .argumentsDelta(delta)
                .build();
    }

    private LlmStreamEvent completed(String toolCallId, String toolName) {
        return LlmStreamEvent.builder()
                .type(LlmStreamEvent.Type.TOOL_CALL_COMPLETED)
                .toolCallId(toolCallId)
                .toolName(toolName)
                .build();
    }
}
