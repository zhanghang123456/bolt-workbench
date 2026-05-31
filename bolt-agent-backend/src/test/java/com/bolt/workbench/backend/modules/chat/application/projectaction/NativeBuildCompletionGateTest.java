package com.bolt.workbench.backend.modules.chat.application.projectaction;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.domain.role.ChatMessageRole;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * native build completion gate 回归测试：覆盖 repair 与稳定失败码判定。
 */
class NativeBuildCompletionGateTest {

    private final NativeBuildCompletionGate gate = new NativeBuildCompletionGate();

    /**
     * repair 临时关闭时，manifest 缺文件直接返回稳定失败码，避免自动续写。
     */
    @Test
    void shouldFailWhenRepairTemporarilyDisabled() {
        ChatExecutionState state = ChatExecutionState.builder()
                .nativeToolModeEnabled(true)
                .nativeManifestDeclared(true)
                .nativeToolCallCount(2)
                .nativeRequiredFilePaths(new java.util.ArrayList<>(List.of("package.json", "src/App.tsx")))
                .nativeWrittenFilePaths(new java.util.ArrayList<>(List.of("package.json")))
                .build();

        NativeBuildCompletionGate.Decision decision = gate.evaluate(
                buildCommand(),
                state,
                List.of(new ChatMessage("1", ChatMessageRole.USER, "build", List.of(), List.of(), List.of(), Map.of())),
                "");

        assertEquals(NativeBuildCompletionGate.Outcome.FAIL, decision.getOutcome());
        assertEquals("native_tool_missing_required_files", decision.getFailureCode());
        assertEquals(0, state.getNativeRepairAttemptCount());
    }

    /**
     * repair 超限后必须返回稳定失败码，防止 command-only 或 partial write 无限续写。
     */
    @Test
    void shouldFailAfterRepairLimitReached() {
        ChatExecutionState state = ChatExecutionState.builder()
                .nativeToolModeEnabled(true)
                .nativeManifestDeclared(true)
                .nativeToolCallCount(1)
                .nativeRepairAttemptCount(2)
                .nativeRequiredFilePaths(new java.util.ArrayList<>(List.of("package.json")))
                .nativeWrittenFilePaths(new java.util.ArrayList<>())
                .build();

        NativeBuildCompletionGate.Decision decision = gate.evaluate(buildCommand(), state, List.of(), "");

        assertEquals(NativeBuildCompletionGate.Outcome.FAIL, decision.getOutcome());
        assertEquals("native_tool_missing_required_files", decision.getFailureCode());
    }

    private ChatExecutionCommand buildCommand() {
        return ChatExecutionCommand.builder()
                .providerName("Deepseek")
                .modelSelection(new ModelSelection("Deepseek", "deepseek-v4-flash"))
                .build();
    }
}
