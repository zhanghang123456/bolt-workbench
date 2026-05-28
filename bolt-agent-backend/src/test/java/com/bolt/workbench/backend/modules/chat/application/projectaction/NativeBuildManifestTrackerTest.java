package com.bolt.workbench.backend.modules.chat.application.projectaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * manifest tracker 回归测试：确保 required files 只来自显式结构化声明。
 */
class NativeBuildManifestTrackerTest {

    private final NativeBuildManifestTracker tracker = new NativeBuildManifestTracker(
            new ProjectActionValidator(),
            new ProjectActionIncrementalJsonParser(new ObjectMapper()));

    /**
     * 完整 manifest 工具调用应提取 required files，并保留原声明顺序。
     */
    @Test
    void shouldParseRequiredFilesFromManifestToolCall() {
        NativeBuildManifestTracker.Session session = tracker.openSession();
        session.onArgumentsDelta(LlmStreamEvent.builder()
                .type(LlmStreamEvent.Type.TOOL_CALL_ARGUMENTS_DELTA)
                .toolCallId("manifest-1")
                .toolName(ProjectActionToolDescriptors.PROJECT_DECLARE_MANIFEST)
                .argumentsDelta("{\"schemaVersion\":\"project-action.v1\",\"requiredFiles\":[\"package.json\",\"src/App.tsx\"]}")
                .build());

        NativeBuildManifestTracker.ManifestDeclaration declaration = session.onToolCallCompleted(LlmStreamEvent.builder()
                .type(LlmStreamEvent.Type.TOOL_CALL_COMPLETED)
                .toolCallId("manifest-1")
                .toolName(ProjectActionToolDescriptors.PROJECT_DECLARE_MANIFEST)
                .build());

        assertEquals(List.of("package.json", "src/App.tsx"), declaration.requiredFiles());
    }

    /**
     * 缺少 requiredFiles 时必须拒绝，避免后端在无 manifest 事实时错误 completed。
     */
    @Test
    void shouldRejectManifestWithoutRequiredFiles() {
        NativeBuildManifestTracker.Session session = tracker.openSession();
        session.onArgumentsDelta(LlmStreamEvent.builder()
                .type(LlmStreamEvent.Type.TOOL_CALL_ARGUMENTS_DELTA)
                .toolCallId("manifest-2")
                .toolName(ProjectActionToolDescriptors.PROJECT_DECLARE_MANIFEST)
                .argumentsDelta("{\"schemaVersion\":\"project-action.v1\",\"requiredFiles\":[]}")
                .build());

        assertThrows(RuntimeException.class, () -> session.onToolCallCompleted(LlmStreamEvent.builder()
                .type(LlmStreamEvent.Type.TOOL_CALL_COMPLETED)
                .toolCallId("manifest-2")
                .toolName(ProjectActionToolDescriptors.PROJECT_DECLARE_MANIFEST)
                .build()));
    }
}
