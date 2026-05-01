package com.bolt.workbench.backend.modules.context.application;

import com.bolt.workbench.backend.modules.context.contract.dto.ContextPreparationMetadataDto;
import com.bolt.workbench.backend.modules.context.contract.serializer.ContextAnnotationMapper;
import com.bolt.workbench.backend.modules.context.domain.ChatContextSummary;
import com.bolt.workbench.backend.modules.context.domain.ContextAnnotationSnapshot;
import com.bolt.workbench.backend.modules.context.domain.ContextMessage;
import com.bolt.workbench.backend.modules.context.domain.MessageSanitizationPolicy;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileIndex;
import com.bolt.workbench.backend.modules.context.infrastructure.workspace.WorkspaceFileIndexBuilder;
import com.bolt.workbench.backend.modules.context.contract.parser.LegacyContextAnnotationParser;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 对后续 Chat 模块暴露统一 Context 准备入口，串联索引、清洗、summary、selection 和 annotation 映射。
 */
@Service
public class ContextPreparationApplicationService {

    private final ContextProperties contextProperties;
    private final WorkspaceFileIndexBuilder workspaceFileIndexBuilder;
    private final MessageSanitizationPolicy messageSanitizationPolicy;
    private final LegacyContextAnnotationParser legacyContextAnnotationParser;
    private final ChatSummaryApplicationService chatSummaryApplicationService;
    private final FileContextSelectionApplicationService fileContextSelectionApplicationService;
    private final ContextAnnotationMapper contextAnnotationMapper;

    public ContextPreparationApplicationService(
            ContextProperties contextProperties,
            WorkspaceFileIndexBuilder workspaceFileIndexBuilder,
            MessageSanitizationPolicy messageSanitizationPolicy,
            LegacyContextAnnotationParser legacyContextAnnotationParser,
            ChatSummaryApplicationService chatSummaryApplicationService,
            FileContextSelectionApplicationService fileContextSelectionApplicationService,
            ContextAnnotationMapper contextAnnotationMapper) {
        this.contextProperties = contextProperties;
        this.workspaceFileIndexBuilder = workspaceFileIndexBuilder;
        this.messageSanitizationPolicy = messageSanitizationPolicy;
        this.legacyContextAnnotationParser = legacyContextAnnotationParser;
        this.chatSummaryApplicationService = chatSummaryApplicationService;
        this.fileContextSelectionApplicationService = fileContextSelectionApplicationService;
        this.contextAnnotationMapper = contextAnnotationMapper;
    }

    /**
     * 在一个入口内完成 Context 阶段的启停判断和子流程编排，让 1.5 只消费结构化结果。
     */
    public ContextPreparationResult prepare(ContextPreparationCommand command, ContextProgressSink progressSink) {
        WorkspaceFileIndex workspaceFileIndex = workspaceFileIndexBuilder.build(command.getFiles());
        List<ContextMessage> sanitizedMessages = messageSanitizationPolicy.sanitizeAll(command.getMessages());
        ContextAnnotationSnapshot annotationSnapshot = legacyContextAnnotationParser.parse(sanitizedMessages);

        if (!contextOptimizationEnabled(command)) {
            return disabledResult("context-optimization-disabled", sanitizedMessages, annotationSnapshot);
        }
        if (workspaceFileIndex.getAvailableAbsolutePaths().isEmpty()) {
            return disabledResult("no-available-files", sanitizedMessages, annotationSnapshot);
        }

        emit(progressSink, "summary", "in-progress", "Analysing Request");
        ChatSummaryResult chatSummaryResult = chatSummaryApplicationService.generate(ChatSummaryCommand.builder()
                .requestContext(command.getRequestContext())
                .modelSelection(command.getModelSelection())
                .providerName(command.getProviderName())
                .options(command.getOptions())
                .requestBodyApiKeys(command.getRequestBodyApiKeys())
                .providerConfig(command.getProviderConfig())
                .sanitizedMessages(sanitizedMessages)
                .build());
        emit(progressSink, "summary", "complete", "Analysis Complete");

        emit(progressSink, "context", "in-progress", "Determining Files to Read");
        FileContextSelectionResult fileContextSelectionResult = fileContextSelectionApplicationService.select(FileContextSelectionCommand.builder()
                .requestContext(command.getRequestContext())
                .modelSelection(command.getModelSelection())
                .providerName(command.getProviderName())
                .options(command.getOptions())
                .requestBodyApiKeys(command.getRequestBodyApiKeys())
                .providerConfig(command.getProviderConfig())
                .sanitizedMessages(sanitizedMessages)
                .workspaceFileIndex(workspaceFileIndex)
                .summary(chatSummaryResult.getSummary())
                .currentCodeContextBuffer(annotationSnapshot.getCodeContextBuffer())
                .maxContextFiles(resolveMaxContextFiles(command))
                .build());
        emit(progressSink, "context", "complete", "Code Files Selected");

        ChatContextSummary generatedSummary = new ChatContextSummary(
                chatSummaryResult.getSummary(),
                resolveLastMessageId(sanitizedMessages));
        return ContextPreparationResult.builder()
                .enabled(true)
                .sanitizedMessages(sanitizedMessages)
                .recoveredChatSummary(annotationSnapshot.getChatSummary())
                .recoveredCodeContextBuffer(annotationSnapshot.getCodeContextBuffer())
                .generatedSummary(chatSummaryResult.getSummary())
                .selectedFiles(fileContextSelectionResult.getSelectedFiles())
                .selectedRelativePaths(fileContextSelectionResult.getSelectedRelativePaths())
                .contextBuffer(fileContextSelectionResult.getRenderedContextBuffer())
                .chatSummaryAnnotation(contextAnnotationMapper.toChatSummaryAnnotation(generatedSummary))
                .codeContextAnnotation(contextAnnotationMapper.toCodeContextAnnotation(
                        new com.bolt.workbench.backend.modules.context.domain.CodeContextBuffer(fileContextSelectionResult.getSelectedRelativePaths())))
                .usage(ContextUsage.of(chatSummaryResult.getUsage(), fileContextSelectionResult.getUsage()))
                .metadata(new ContextPreparationMetadataDto(true, null))
                .build();
    }

    /**
     * 对禁用分支统一返回结构化结果，确保上游无需再猜测为什么没有触发 LLM。
     */
    private ContextPreparationResult disabledResult(
            String disabledReason,
            List<ContextMessage> sanitizedMessages,
            ContextAnnotationSnapshot annotationSnapshot) {
        return ContextPreparationResult.builder()
                .enabled(false)
                .sanitizedMessages(sanitizedMessages)
                .recoveredChatSummary(annotationSnapshot.getChatSummary())
                .recoveredCodeContextBuffer(annotationSnapshot.getCodeContextBuffer())
                .selectedFiles(List.of())
                .selectedRelativePaths(List.of())
                .contextBuffer("")
                .usage(ContextUsage.of(null, null))
                .metadata(new ContextPreparationMetadataDto(false, disabledReason))
                .build();
    }

    /**
     * 统一发出 progress 更新，避免在主流程里重复硬编码旧协议字段。
     */
    private void emit(ContextProgressSink progressSink, String label, String status, String message) {
        if (progressSink == null) {
            return;
        }
        progressSink.emit(ContextProgressSink.ContextProgressUpdate.of(label, status, message));
    }

    /**
     * 若调用方未显式指定 contextOptimization，则回退到模块默认值。
     */
    private boolean contextOptimizationEnabled(ContextPreparationCommand command) {
        return command.getContextOptimization() != null
                ? command.getContextOptimization()
                : contextProperties.isEnabledDefault();
    }

    /**
     * 优先使用单次命令覆盖值，其次回退到模块默认配置。
     */
    private Integer resolveMaxContextFiles(ContextPreparationCommand command) {
        return command.getMaxContextFiles() != null
                ? command.getMaxContextFiles()
                : contextProperties.getMaxContextFiles();
    }

    /**
     * 新 summary annotation 的 chatId 锚点固定使用本轮最后一条处理后消息 id。
     */
    private String resolveLastMessageId(List<ContextMessage> sanitizedMessages) {
        if (sanitizedMessages == null || sanitizedMessages.isEmpty()) {
            return null;
        }
        ContextMessage lastMessage = sanitizedMessages.get(sanitizedMessages.size() - 1);
        return lastMessage == null ? null : lastMessage.getId();
    }
}
