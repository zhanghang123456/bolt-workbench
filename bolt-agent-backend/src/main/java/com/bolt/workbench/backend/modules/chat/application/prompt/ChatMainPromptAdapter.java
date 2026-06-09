package com.bolt.workbench.backend.modules.chat.application.prompt;

import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptor;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import com.bolt.workbench.backend.modules.llm.application.PromptTemplateApplicationService;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptTemplates;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Chat 主系统 Prompt 固定走项目内置单一模板，彻底切断 prompt DB/version/cache 运行时分支。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatMainPromptAdapter {

    private final PromptTemplateApplicationService promptTemplateApplicationService;

    /**
     * 渲染 Chat 主系统 Prompt；失败时只回退到服务端内置 fallback，避免主链路依赖外部 prompt 运行时。
     */
    public String renderSystemPrompt(
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            String legacySystemPrompt,
            String contextBuffer) {
        Map<String, Object> variables = buildVariables(command, legacySystemPrompt, contextBuffer);
        String renderedPrompt;
        try {
            renderedPrompt = promptTemplateApplicationService.render(PromptTemplates.CHAT_MAIN_SYSTEM_NATIVE_TOOLS_ID, variables);
        } catch (RuntimeException ex) {
            log.warn("Chat main prompt fallback to built-in native-tools template: {}", ex.getMessage());
            renderedPrompt = PromptTemplates.fallbackContent(PromptTemplates.CHAT_MAIN_SYSTEM_NATIVE_TOOLS_ID);
        }
        logRenderedChatMainPrompt(command, executionState, renderedPrompt);
        return renderedPrompt;
    }

    /**
     * 模板变量固定为 system/context/provider/model 四项，保证主链路只依赖最小稳定输入。
     */
    private Map<String, Object> buildVariables(
            ChatExecutionCommand command,
            String legacySystemPrompt,
            String contextBuffer) {
        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("system", nullToEmpty(legacySystemPrompt));
        variables.put("contextBuffer", nullToEmpty(contextBuffer));
        variables.put("provider", nullToEmpty(command == null ? null : command.getProviderName()));
        variables.put("model", nullToEmpty(command == null || command.getModelSelection() == null
                ? null
                : command.getModelSelection().getModel()));
        return variables;
    }

    /**
     * 只记录模板、安全上下文和长度摘要，便于排查而不把完整 prompt 打进日志。
     */
    private void logRenderedChatMainPrompt(
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            String renderedPrompt) {
        int length = renderedPrompt == null ? 0 : renderedPrompt.length();
        log.info(
                "Chat main prompt rendered templateId={} provider={} model={} nativeToolMode={} runId={} toolSchemaHash={} length={}",
                PromptTemplates.CHAT_MAIN_SYSTEM_NATIVE_TOOLS_ID.value(),
                command == null ? null : command.getProviderName(),
                command == null || command.getModelSelection() == null ? null : command.getModelSelection().getModel(),
                true,
                executionState == null || executionState.getRunId() == null ? null : executionState.getRunId().asLong(),
                toolSchemaHash(),
                length);
    }

    /**
     * ACTIVE_SET 的 hash 保留在日志摘要里，便于定位当前主模板下发的工具契约版本。
     */
    private String toolSchemaHash() {
        String hashesJson = ProjectActionToolDescriptors.ACTIVE_SET.stream()
                .map(ProjectActionToolDescriptor::getSchemaHash)
                .sorted()
                .map(hash -> "\"" + hash + "\"")
                .collect(Collectors.joining(",", "[", "]"));
        return ProjectActionToolDescriptors.schemaHash(hashesJson);
    }

    /**
     * 模板变量统一把 null 转成空字符串，避免占位符渲染阶段抛缺参错误。
     */
    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
