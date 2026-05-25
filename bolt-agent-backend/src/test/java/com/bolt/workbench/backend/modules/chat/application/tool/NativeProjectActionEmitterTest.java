package com.bolt.workbench.backend.modules.chat.application.tool;

import static org.assertj.core.api.Assertions.assertThat;

import com.bolt.workbench.backend.contract.dto.stream.ProjectActionEventDto;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionStreamEventMapper;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.NativeToolCallEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * NativeProjectActionEmitter 回归测试：覆盖 artifact lifecycle、sequence、actionId fallback 与 validator error。
 */
class NativeProjectActionEmitterTest {

    private final ProjectActionValidator validator = new ProjectActionValidator();
    private final ProjectActionStreamEventMapper eventMapper = new ProjectActionStreamEventMapper();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final NativeToolCallAdapter adapter = new NativeToolCallAdapter(validator, eventMapper, objectMapper);
    private final NativeProjectActionEmitter emitter =
            new NativeProjectActionEmitter(adapter, eventMapper, validator, objectMapper);

    /**
     * 多文件 tool calls 应生成单个完整 artifact lifecycle，sequence 在 run 内单调递增。
     */
    @Test
    void shouldEmitSingleArtifactLifecycleForMultipleFiles() {
        NativeProjectActionEmissionResult result = emitter.emit("trace", "run-1", List.of(
                writeFile("tool-1", "src/App.tsx", "hello"),
                writeFile("tool-2", "src/main.ts", "boot")));

        List<ProjectActionEventDto> events = result.getEvents();
        assertThat(events).extracting(ProjectActionEventDto::getEvent)
                .containsExactly(
                        "artifact.open",
                        "file.open", "file.delta", "file.close",
                        "file.open", "file.delta", "file.close",
                        "artifact.close");
        assertThat(events).extracting(ProjectActionEventDto::getSequence)
                .containsExactly(1, 2, 3, 4, 5, 6, 7, 8);
        assertThat(events).allSatisfy(event -> assertThat(event.getArtifactId()).isEqualTo("native-tools-run-1"));
        assertThat(result.getAcceptedActionCount()).isEqualTo(2);
        assertThat(result.getRejectedActionCount()).isZero();
    }

    /**
     * provider 未返回 toolCallId 时生成稳定 action-{n}，避免前端缺 actionId。
     */
    @Test
    void shouldGenerateStableActionIdWhenProviderIdMissing() {
        NativeProjectActionEmissionResult result = emitter.emit("trace", "run-1", List.of(
                writeFile(null, "src/App.tsx", "hello")));

        assertThat(result.getEvents().get(1).getActionId()).isEqualTo("action-1");
    }

    /**
     * valid command 应生成 shell.action，并被统计为 accepted action。
     */
    @Test
    void shouldEmitShellActionForValidCommand() {
        NativeProjectActionEmissionResult result = emitter.emit("trace", "run-1", List.of(
                runCommand("cmd-1", "npm install")));

        assertThat(result.getEvents()).extracting(ProjectActionEventDto::getEvent)
                .containsExactly("artifact.open", "shell.action", "artifact.close");
        assertThat(result.getAcceptedActionCount()).isEqualTo(1);
    }

    /**
     * invalid JSON 只生成 action.error，不得继续发成功 file/shell 事件。
     */
    @Test
    void shouldEmitActionErrorForInvalidJson() {
        NativeProjectActionEmissionResult result = emitter.emit("trace", "run-1", List.of(
                new NativeToolCallEvent("bad-1", "project_write_file", "{not-json")));

        assertThat(result.getEvents()).extracting(ProjectActionEventDto::getEvent)
                .containsExactly("artifact.open", "action.error", "artifact.close");
        assertThat(result.getRejectedActionCount()).isEqualTo(1);
    }

    /**
     * 缺 schemaVersion 由 adapter/validator 转为 action.error。
     */
    @Test
    void shouldEmitActionErrorForMissingSchemaVersion() {
        NativeProjectActionEmissionResult result = emitter.emit("trace", "run-1", List.of(
                new NativeToolCallEvent("bad-1", "project_write_file",
                        "{\"filePath\":\"src/App.tsx\",\"operation\":\"write\",\"content\":\"x\"}")));

        ProjectActionEventDto error = result.getEvents().get(1);
        assertThat(error.getEvent()).isEqualTo("action.error");
        assertThat(error.getPayload()).containsEntry("code", ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID);
    }

    /**
     * operation 非 write 由 adapter/validator 转为 action.error。
     */
    @Test
    void shouldEmitActionErrorForUnsupportedOperation() {
        NativeProjectActionEmissionResult result = emitter.emit("trace", "run-1", List.of(
                new NativeToolCallEvent("bad-1", "project_write_file",
                        "{\"schemaVersion\":\"project-action.v1\",\"filePath\":\"src/App.tsx\",\"operation\":\"append\",\"content\":\"x\"}")));

        ProjectActionEventDto error = result.getEvents().get(1);
        assertThat(error.getEvent()).isEqualTo("action.error");
        assertThat(error.getPayload()).containsEntry("code", ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID);
    }

    /**
     * 超过单响应文件数量配额时，超额 action 只生成 action.error。
     */
    @Test
    void shouldEmitActionErrorWhenFileQuotaExceeded() {
        List<NativeToolCallEvent> calls = java.util.stream.IntStream.rangeClosed(1, ProjectActionValidator.MAX_FILES_PER_RESPONSE + 1)
                .mapToObj(index -> writeFile("tool-" + index, "src/file" + index + ".txt", "x"))
                .toList();

        NativeProjectActionEmissionResult result = emitter.emit("trace", "run-1", calls);

        assertThat(result.getRejectedActionCount()).isEqualTo(1);
        assertThat(result.getEvents()).extracting(ProjectActionEventDto::getEvent)
                .contains("action.error");
        ProjectActionEventDto error = result.getEvents().stream()
                .filter(event -> "action.error".equals(event.getEvent()))
                .findFirst()
                .orElseThrow();
        assertThat(error.getPayload()).containsEntry("code", ProjectActionValidator.CODE_FILE_COUNT_EXCEEDED);
    }

    /**
     * 无 tool calls 由上游处理 no-call 故障，emitter 不伪造 artifact。
     */
    @Test
    void shouldReturnEmptyResultForNoToolCalls() {
        NativeProjectActionEmissionResult result = emitter.emit("trace", "run-1", List.of());

        assertThat(result.getEvents()).isEmpty();
        assertThat(result.getAcceptedActionCount()).isZero();
        assertThat(result.getRejectedActionCount()).isZero();
    }

    /**
     * 构造合法 write_file tool call，避免每个测试重复 JSON 字符串。
     */
    private NativeToolCallEvent writeFile(String id, String filePath, String content) {
        String json = """
                {"schemaVersion":"project-action.v1","filePath":"%s","operation":"write","content":"%s"}
                """.formatted(filePath, content);
        return new NativeToolCallEvent(id, "project_write_file", json);
    }

    /**
     * 构造合法 run_command tool call，覆盖 shell action 路径。
     */
    private NativeToolCallEvent runCommand(String id, String command) {
        String json = """
                {"schemaVersion":"project-action.v1","command":"%s"}
                """.formatted(command);
        return new NativeToolCallEvent(id, "project_run_command", json);
    }
}
