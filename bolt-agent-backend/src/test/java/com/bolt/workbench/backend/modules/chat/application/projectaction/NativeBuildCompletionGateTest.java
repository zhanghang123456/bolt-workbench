package com.bolt.workbench.backend.modules.chat.application.projectaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
     * manifest 已声明但缺文件时，第一次应进入 repair，并列出缺失文件。
     */
    @Test
    void shouldRequestRepairWhenRequiredFilesAreMissing() {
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

        assertTrue(decision.shouldRepair());
        assertEquals(1, state.getNativeRepairAttemptCount());
        String repairMessage = String.valueOf(decision.getNextMessages().get(decision.getNextMessages().size() - 1).getContent());
        assertTrue(repairMessage.contains("src/App.tsx"));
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
