package com.bolt.workbench.backend.modules.chat.application.projectaction;

import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.domain.role.ChatMessageRole;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import lombok.Getter;
import org.springframework.stereotype.Component;

/**
 * build/native 完成门禁：将 provider 的 tool_calls 停止信号与业务上的项目完成显式区分。
 */
@Component
public class NativeBuildCompletionGate {

    private static final int MAX_REPAIR_ATTEMPTS = 2;

    /**
     * 根据 manifest、已写文件与 repair 次数决定本轮 run 是完成、repair 还是失败。
     */
    public Decision evaluate(
            ChatExecutionCommand command,
            ChatExecutionState state,
            List<ChatMessage> messages,
            String assistantResponse) {
        if (state == null || !state.isNativeToolModeEnabled()) {
            return Decision.complete();
        }
        if (state.getNativeToolCallCount() <= 0) {
            return repairOrFail(
                    command,
                    state,
                    messages,
                    assistantResponse,
                    "native_tool_no_call",
                    "Provider did not return native project tool calls",
                    "You did not call any native project tools. Continue by calling project_declare_manifest once, then call project_write_file for the required files. Do not reply with prose only.");
        }
        if (!state.isNativeManifestDeclared()) {
            return repairOrFail(
                    command,
                    state,
                    messages,
                    assistantResponse,
                    "native_tool_missing_manifest",
                    "Build run did not declare required files via project_declare_manifest",
                    "You must first call project_declare_manifest exactly once with the required workspace-relative files for this build run, then call project_write_file for the missing files only.");
        }
        List<String> missingFiles = resolveMissingFiles(state);
        if (!missingFiles.isEmpty()) {
            return repairOrFail(
                    command,
                    state,
                    messages,
                    assistantResponse,
                    "native_tool_missing_required_files",
                    "Build run did not write all required files declared in project_declare_manifest",
                    "You declared these required files but did not write them yet:\n- "
                            + String.join("\n- ", missingFiles)
                            + "\nThe manifest has already been accepted. Do not call project_declare_manifest again."
                            + "\nContinue by calling project_write_file for the missing files only, with complete file contents and no explanatory prose."
                            + "\nDo not use project_run_command instead of writing these files.");
        }
        return Decision.complete();
    }

    /**
     * 计算仍未完成的 required files，保持 manifest 顺序便于 repair prompt 直接复用。
     */
    private List<String> resolveMissingFiles(ChatExecutionState state) {
        List<String> missingFiles = new ArrayList<>();
        List<String> requiredFiles = state.getNativeRequiredFilePaths() == null ? List.of() : state.getNativeRequiredFilePaths();
        List<String> writtenFiles = state.getNativeWrittenFilePaths() == null ? List.of() : state.getNativeWrittenFilePaths();
        for (String requiredFile : requiredFiles) {
            if (!writtenFiles.contains(requiredFile)) {
                missingFiles.add(requiredFile);
            }
        }
        return missingFiles;
    }

    /**
     * repair 次数未超限时生成受控续写消息；超限后返回稳定失败码供主链路输出 run.failed。
     */
    private Decision repairOrFail(
            ChatExecutionCommand command,
            ChatExecutionState state,
            List<ChatMessage> messages,
            String assistantResponse,
            String failureCode,
            String failureMessage,
            String repairPrompt) {
        int attempts = state.getNativeRepairAttemptCount();
        if (attempts >= MAX_REPAIR_ATTEMPTS) {
            state.recordNativeFailureCode(failureCode);
            return Decision.fail(failureCode, failureMessage);
        }
        state.recordNativeRepairAttempt();
        return Decision.repair(buildRepairMessages(command, messages, assistantResponse, repairPrompt));
    }

    /**
     * repair 续写沿用现有消息协议：必要时先补本段 assistant 文本，再追加一条 user repair 指令。
     */
    private List<ChatMessage> buildRepairMessages(
            ChatExecutionCommand command,
            List<ChatMessage> messages,
            String assistantResponse,
            String repairPrompt) {
        List<ChatMessage> nextMessages = messages == null ? new ArrayList<>() : new ArrayList<>(messages);
        if (assistantResponse != null && !assistantResponse.isBlank()) {
            nextMessages.add(new ChatMessage(
                    null,
                    ChatMessageRole.ASSISTANT,
                    assistantResponse,
                    List.of(),
                    List.of(),
                    List.of(),
                    new LinkedHashMap<>()));
        }
        nextMessages.add(new ChatMessage(
                null,
                ChatMessageRole.USER,
                formatRepairMessage(command, repairPrompt),
                List.of(),
                List.of(),
                List.of(),
                new LinkedHashMap<>()));
        return nextMessages;
    }

    /**
     * repair 指令保持与前端既有消息格式一致，避免 provider 解析时丢失 model/provider 续写上下文。
     */
    private String formatRepairMessage(ChatExecutionCommand command, String repairPrompt) {
        String model = command == null || command.getModelSelection() == null || command.getModelSelection().getModel() == null
                ? ""
                : command.getModelSelection().getModel();
        String provider = command == null || command.getProviderName() == null ? "" : command.getProviderName();
        return "[Model: " + model + "]\n\n[Provider: " + provider + "]\n\n" + repairPrompt;
    }

    /**
     * 完成门禁决策对象：完成、repair、失败三态只暴露主链路真正需要的最小字段。
     */
    @Getter
    public static class Decision {
        private final Outcome outcome;
        private final List<ChatMessage> nextMessages;
        private final String failureCode;
        private final String failureMessage;

        private Decision(Outcome outcome, List<ChatMessage> nextMessages, String failureCode, String failureMessage) {
            this.outcome = outcome;
            this.nextMessages = nextMessages == null ? List.of() : List.copyOf(nextMessages);
            this.failureCode = failureCode;
            this.failureMessage = failureMessage;
        }

        public static Decision complete() {
            return new Decision(Outcome.COMPLETE, List.of(), null, null);
        }

        public static Decision repair(List<ChatMessage> nextMessages) {
            return new Decision(Outcome.REPAIR, nextMessages, null, null);
        }

        public static Decision fail(String failureCode, String failureMessage) {
            return new Decision(Outcome.FAIL, List.of(), failureCode, failureMessage);
        }

        public boolean shouldComplete() {
            return outcome == Outcome.COMPLETE;
        }

        public boolean shouldRepair() {
            return outcome == Outcome.REPAIR;
        }
    }

    public enum Outcome {
        COMPLETE,
        REPAIR,
        FAIL
    }
}
