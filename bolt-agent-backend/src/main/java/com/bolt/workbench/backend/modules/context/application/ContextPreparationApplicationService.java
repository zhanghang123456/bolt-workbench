package com.bolt.workbench.backend.modules.context.application;

import com.bolt.workbench.backend.modules.context.contract.dto.ContextPreparationMetadataDto;
import com.bolt.workbench.backend.modules.context.contract.dto.WorkspaceFileInputDto;
import com.bolt.workbench.backend.modules.context.application.fingerprint.ContextFingerprintService;
import com.bolt.workbench.backend.modules.context.application.policy.ContextSnapshotPolicyFactory;
import com.bolt.workbench.backend.modules.context.application.snapshot.ContextSnapshotAssembler;
import com.bolt.workbench.backend.modules.context.application.snapshot.ContextSnapshotBuildCommand;
import com.bolt.workbench.backend.modules.context.application.trace.ContextPreparationStageTimer;
import com.bolt.workbench.backend.modules.context.application.trace.ContextPreparationTraceBuilder;
import com.bolt.workbench.backend.modules.context.domain.ChatContextSummary;
import com.bolt.workbench.backend.modules.context.domain.CodeContextBuffer;
import com.bolt.workbench.backend.modules.context.domain.ContextAnnotationSnapshot;
import com.bolt.workbench.backend.modules.context.domain.ContextMessage;
import com.bolt.workbench.backend.modules.context.domain.IgnoredPathPolicy;
import com.bolt.workbench.backend.modules.context.domain.MessageSanitizationPolicy;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileIndex;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextPreparationStage;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectionSource;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshot;
import com.bolt.workbench.backend.modules.context.infrastructure.workspace.WorkspaceFileIndexBuilder;
import com.bolt.workbench.backend.modules.context.contract.parser.LegacyContextAnnotationParser;
import java.util.List;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import org.springframework.stereotype.Service;

/**
 * 对后续 Chat 模块暴露统一 Context 准备入口，串联索引、清洗、summary、selection 和 annotation 映射。
 */
@Service
public class ContextPreparationApplicationService {
    private final IgnoredPathPolicy ignoredPathPolicy = new IgnoredPathPolicy();

    private final ContextProperties contextProperties;
    private final WorkspaceFileIndexBuilder workspaceFileIndexBuilder;
    private final MessageSanitizationPolicy messageSanitizationPolicy;
    private final LegacyContextAnnotationParser legacyContextAnnotationParser;
    private final ChatSummaryApplicationService chatSummaryApplicationService;
    private final FileContextSelectionApplicationService fileContextSelectionApplicationService;
    private final ContextSnapshotPolicyFactory contextSnapshotPolicyFactory;
    private final ContextFingerprintService contextFingerprintService;
    private final ContextSnapshotAssembler contextSnapshotAssembler;

    public ContextPreparationApplicationService(
            ContextProperties contextProperties,
            WorkspaceFileIndexBuilder workspaceFileIndexBuilder,
            MessageSanitizationPolicy messageSanitizationPolicy,
            LegacyContextAnnotationParser legacyContextAnnotationParser,
            ChatSummaryApplicationService chatSummaryApplicationService,
            FileContextSelectionApplicationService fileContextSelectionApplicationService,
            ContextSnapshotPolicyFactory contextSnapshotPolicyFactory,
            ContextFingerprintService contextFingerprintService,
            ContextSnapshotAssembler contextSnapshotAssembler) {
        this.contextProperties = contextProperties;
        this.workspaceFileIndexBuilder = workspaceFileIndexBuilder;
        this.messageSanitizationPolicy = messageSanitizationPolicy;
        this.legacyContextAnnotationParser = legacyContextAnnotationParser;
        this.chatSummaryApplicationService = chatSummaryApplicationService;
        this.fileContextSelectionApplicationService = fileContextSelectionApplicationService;
        this.contextSnapshotPolicyFactory = contextSnapshotPolicyFactory;
        this.contextFingerprintService = contextFingerprintService;
        this.contextSnapshotAssembler = contextSnapshotAssembler;
    }

    /**
     * 在一个入口内完成 Context 阶段的启停判断和子流程编排，让 1.5 只消费结构化结果。
     */
    public ContextPreparationResult prepare(ContextPreparationCommand command, ContextProgressSink progressSink) {
        ContextPreparationTraceBuilder traceBuilder = new ContextPreparationTraceBuilder();
        traceBuilder.completed(ContextPreparationStage.CREATED, 0L, Map.of(
                "contextOptimizationProvided", command != null && command.getContextOptimization() != null));

        WorkspaceFileIndex workspaceFileIndex;
        ContextPreparationStageTimer timer = ContextPreparationStageTimer.start();
        try {
            workspaceFileIndex = workspaceFileIndexBuilder.build(command.getFiles());
            traceBuilder.completed(ContextPreparationStage.WORKSPACE_INDEXED, timer.elapsedMs(), Map.of(
                    "availableFileCount", workspaceFileIndex.getAvailableAbsolutePaths().size()));
        } catch (RuntimeException exception) {
            traceBuilder.failed(ContextPreparationStage.WORKSPACE_INDEX_FAILED, "WORKSPACE_INDEX_FAILED", "Workspace file index failed", exception);
            traceBuilder.failed(ContextPreparationStage.FAILED, "CONTEXT_PREPARATION_FAILED", "Context preparation failed", exception);
            throw exception;
        }

        timer = ContextPreparationStageTimer.start();
        List<ContextMessage> sanitizedMessages = messageSanitizationPolicy.sanitizeAll(command.getMessages());
        traceBuilder.completed(ContextPreparationStage.MESSAGE_SANITIZED, timer.elapsedMs(), Map.of(
                "messageCount", sanitizedMessages.size()));

        timer = ContextPreparationStageTimer.start();
        ContextAnnotationSnapshot annotationSnapshot = legacyContextAnnotationParser.parse(sanitizedMessages);
        traceBuilder.completed(ContextPreparationStage.COMMAND_PARSED, timer.elapsedMs(), Map.of(
                "hasRecoveredSummary", annotationSnapshot.getChatSummary() != null,
                "hasRecoveredCodeContext", annotationSnapshot.getCodeContextBuffer() != null));

        if (!contextOptimizationEnabled(command)) {
            traceBuilder.skipped(ContextPreparationStage.SUMMARY_SKIPPED, "context-optimization-disabled");
            traceBuilder.skipped(ContextPreparationStage.FILE_SELECTION_SKIPPED, "context-optimization-disabled");
            return disabledResult("context-optimization-disabled", sanitizedMessages, annotationSnapshot, traceBuilder);
        }
        if (workspaceFileIndex.getAvailableAbsolutePaths().isEmpty()) {
            traceBuilder.skipped(ContextPreparationStage.SUMMARY_SKIPPED, "no-available-files");
            traceBuilder.skipped(ContextPreparationStage.FILE_SELECTION_SKIPPED, "no-available-files");
            return disabledResult("no-available-files", sanitizedMessages, annotationSnapshot, traceBuilder);
        }

        String contextPolicyVersion = "context-policy-v1";
        String ignoredPathPolicyVersion = resolveIgnoredPathPolicyVersion(command.getFiles());
        String lockedFilePolicyVersion = resolveLockedFilePolicyVersion(command.getFiles());

        emit(progressSink, "summary", "in-progress", "Analysing Request");
        ChatSummaryResult chatSummaryResult;
        boolean degraded = false;
        timer = ContextPreparationStageTimer.start();
        try {
            chatSummaryResult = chatSummaryApplicationService.generate(ChatSummaryCommand.builder()
                    .requestContext(command.getRequestContext())
                    .modelSelection(command.getModelSelection())
                    .providerName(command.getProviderName())
                    .options(command.getOptions())
                    .requestBodyApiKeys(command.getRequestBodyApiKeys())
                    .providerConfig(command.getProviderConfig())
                    .sanitizedMessages(sanitizedMessages)
                    .build());
            if (chatSummaryResult.isSkipped()) {
                degraded = true;
                traceBuilder.skipped(ContextPreparationStage.SUMMARY_SKIPPED, "provider-fallback-exhausted");
                traceBuilder.warning("SUMMARY_SKIPPED", "Summary generation skipped after provider fallback exhausted", Map.of(
                        "fallback", true));
            } else {
                traceBuilder.completed(ContextPreparationStage.SUMMARY_GENERATED, timer.elapsedMs(), Map.of(
                        "summaryCharCount", safeLength(chatSummaryResult.getSummary()),
                        "fallback", false));
            }
        } catch (RuntimeException exception) {
            degraded = true;
            chatSummaryResult = ChatSummaryResult.builder()
                    .summary(resolveFallbackSummary(annotationSnapshot))
                    .build();
            traceBuilder.failed(ContextPreparationStage.SUMMARY_FAILED, "SUMMARY_FAILED", "Summary generation failed", exception);
            traceBuilder.warning("SUMMARY_FALLBACK", "Summary generation failed, fallback summary is used", Map.of(
                    "fallback", true,
                    "hasRecoveredSummary", annotationSnapshot.getChatSummary() != null));
        }
        emit(progressSink, "summary", "complete", "Analysis Complete");

        emit(progressSink, "context", "in-progress", "Determining Files to Read");
        FileContextSelectionResult fileContextSelectionResult;
        timer = ContextPreparationStageTimer.start();
        try {
            fileContextSelectionResult = fileContextSelectionApplicationService.select(FileContextSelectionCommand.builder()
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
            long selectionLatencyMs = timer.elapsedMs();
            if (fileContextSelectionResult.getSelectionSource() == ContextSelectionSource.HEURISTIC_FALLBACK) {
                degraded = true;
                traceBuilder.warning("FILE_SELECTION_HEURISTIC_FALLBACK", "File selection used heuristic fallback", Map.of(
                        "fallback", true,
                        "selectedFileCount", fileContextSelectionResult.getSelectedRelativePaths().size()));
            }
            traceBuilder.completed(ContextPreparationStage.FILE_SELECTION_COMPLETED, selectionLatencyMs, Map.of(
                    "selectedFileCount", fileContextSelectionResult.getSelectedRelativePaths().size()));
            traceBuilder.completed(ContextPreparationStage.BUFFER_RENDERED, 0L, Map.of(
                    "contextBufferCharCount", safeLength(fileContextSelectionResult.getRenderedContextBuffer())));
        } catch (ContextBufferRenderException exception) {
            traceBuilder.failed(ContextPreparationStage.BUFFER_RENDER_FAILED, "BUFFER_RENDER_FAILED", "Context buffer render failed", exception);
            if (contextProperties.isStrictFileSelection()) {
                traceBuilder.failed(ContextPreparationStage.FAILED, "CONTEXT_PREPARATION_FAILED", "Context preparation failed", exception);
                throw exception;
            }
            degraded = true;
            fileContextSelectionResult = FileContextSelectionResult.builder()
                    .selectedFiles(List.of())
                    .selectedRelativePaths(List.of())
                    .renderedContextBuffer("")
                    .build();
            traceBuilder.warning("BUFFER_RENDER_FALLBACK", "Context buffer render failed, empty context buffer is used", Map.of("fallback", true));
        } catch (RuntimeException exception) {
            traceBuilder.failed(ContextPreparationStage.FILE_SELECTION_FAILED, "FILE_SELECTION_FAILED", "File context selection failed", exception);
            if (contextProperties.isStrictFileSelection()) {
                traceBuilder.failed(ContextPreparationStage.FAILED, "CONTEXT_PREPARATION_FAILED", "Context preparation failed", exception);
                throw exception;
            }
            degraded = true;
            fileContextSelectionResult = FileContextSelectionResult.builder()
                    .selectedFiles(List.of())
                    .selectedRelativePaths(List.of())
                    .renderedContextBuffer("")
                    .build();
            traceBuilder.warning("FILE_SELECTION_FALLBACK", "File context selection failed, empty context buffer is used", Map.of("fallback", true));
            traceBuilder.completed(ContextPreparationStage.BUFFER_RENDERED, 0L, Map.of(
                    "contextBufferCharCount", 0,
                    "fallback", true));
        }
        emit(progressSink, "context", "complete", "Code Files Selected");
        warnIfVersionUnknown(traceBuilder, "SUMMARY_PROMPT_TEMPLATE_VERSION_MISSING", chatSummaryResult.getPromptTemplateVersion());
        warnIfVersionUnknown(traceBuilder, "SELECTOR_PROMPT_TEMPLATE_VERSION_MISSING", fileContextSelectionResult.getPromptTemplateVersion());

        ContextSnapshot snapshot = contextSnapshotAssembler.assemble(ContextSnapshotBuildCommand.builder()
                .preparationCommand(command.toBuilder().requestMessageId(resolveLastMessageIdValueObject(sanitizedMessages)).build())
                .summaryResult(chatSummaryResult)
                .fileSelectionResult(fileContextSelectionResult)
                .contextBuffer(fileContextSelectionResult.getRenderedContextBuffer())
                .usage(ContextUsage.of(chatSummaryResult.getUsage(), fileContextSelectionResult.getUsage()))
                .trace(traceBuilder.build())
                .fingerprint(contextFingerprintService.calculate(command))
                .policy(contextSnapshotPolicyFactory.create())
                .contextPolicyVersion(contextPolicyVersion)
                .summaryPromptTemplateId(chatSummaryResult.getPromptTemplateId())
                .summaryPromptTemplateVersion(chatSummaryResult.getPromptTemplateVersion())
                .selectorPromptTemplateId(fileContextSelectionResult.getPromptTemplateId())
                .selectorPromptTemplateVersion(fileContextSelectionResult.getPromptTemplateVersion())
                .ignoredPathPolicyVersion(ignoredPathPolicyVersion)
                .lockedFilePolicyVersion(lockedFilePolicyVersion)
                .build());
        ContextPreparationResult result = contextSnapshotAssembler.deriveResult(snapshot);
        result.setSanitizedMessages(sanitizedMessages);
        result.setRecoveredChatSummary(annotationSnapshot.getChatSummary());
        result.setRecoveredCodeContextBuffer(annotationSnapshot.getCodeContextBuffer());
        result.setSelectedFiles(fileContextSelectionResult.getSelectedFiles());
        result.setUsage(ContextUsage.of(chatSummaryResult.getUsage(), fileContextSelectionResult.getUsage()));
        result.setMetadata(new ContextPreparationMetadataDto(true, degraded ? "partial" : null));
        result.setContextBuffer(fileContextSelectionResult.getRenderedContextBuffer());
        result.setSummary(chatSummaryResult.isSkipped() ? null : chatSummaryResult.getSummary());
        return result;
    }

    /**
     * 对禁用分支统一返回结构化结果，确保上游无需再猜测为什么没有触发 LLM。
     */
    private ContextPreparationResult disabledResult(
            String disabledReason,
            List<ContextMessage> sanitizedMessages,
            ContextAnnotationSnapshot annotationSnapshot,
            ContextPreparationTraceBuilder traceBuilder) {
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
                .annotationSnapshot(new ContextAnnotationSnapshot(
                        annotationSnapshot.getChatSummary(),
                        annotationSnapshot.getCodeContextBuffer()))
                .build();
    }

    /**
     * 版本缺失仅记录 warning，不阻断 Context 主链路。
     */
    private void warnIfVersionUnknown(ContextPreparationTraceBuilder traceBuilder, String warningCode, String version) {
        if (version == null || version.isBlank() || "unknown".equals(version)) {
            traceBuilder.warning(warningCode, "Prompt template version missing, fallback to unknown", Map.of(
                    "version", version == null ? "unknown" : version));
        }
    }

    /**
     * ignored path 版本使用规则命中路径哈希，保证同输入稳定可重放。
     */
    private String resolveIgnoredPathPolicyVersion(Map<String, WorkspaceFileInputDto> files) {
        ArrayList<String> ignoredPaths = new ArrayList<>();
        filesOrEmpty(files).forEach((path, ignored) -> {
            if (ignoredPathPolicy.isIgnored(normalizePath(path))) {
                ignoredPaths.add(normalizePath(path));
            }
        });
        ignoredPaths.sort(String::compareTo);
        return sha256(String.join("\n", ignoredPaths));
    }

    /**
     * locked policy 版本使用锁定规则哈希，覆盖 isLocked 与 lockedByFolder 两类来源。
     */
    private String resolveLockedFilePolicyVersion(Map<String, WorkspaceFileInputDto> files) {
        ArrayList<String> lockedPaths = new ArrayList<>();
        filesOrEmpty(files).forEach((path, file) -> {
            if (file != null && (Boolean.TRUE.equals(file.getIsLocked())
                    || (file.getLockedByFolder() != null && !file.getLockedByFolder().isBlank()))) {
                lockedPaths.add(normalizePath(path)
                        + "|folder=" + normalizePath(file.getLockedByFolder())
                        + "|locked=" + Boolean.TRUE.equals(file.getIsLocked()));
            }
        });
        lockedPaths.sort(String::compareTo);
        return sha256(String.join("\n", lockedPaths));
    }

    private Map<String, WorkspaceFileInputDto> filesOrEmpty(Map<String, WorkspaceFileInputDto> files) {
        return files == null ? Map.of() : files;
    }

    private String normalizePath(String path) {
        if (path == null) {
            return "";
        }
        return path.replace('\\', '/').replaceAll("/{2,}", "/").replaceFirst("^/+", "");
    }

    private String sha256(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((content == null ? "" : content).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 not available", exception);
        }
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
    private com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageId resolveLastMessageIdValueObject(List<ContextMessage> sanitizedMessages) {
        if (sanitizedMessages == null || sanitizedMessages.isEmpty()) {
            return null;
        }
        ContextMessage lastMessage = sanitizedMessages.get(sanitizedMessages.size() - 1);
        return lastMessage == null || lastMessage.getId() == null
                ? null
                : new com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageId(lastMessage.getId());
    }

    /**
     * summary 失败时优先复用旧 summary，确保可降级分支仍有稳定输入。
     */
    private String resolveFallbackSummary(ContextAnnotationSnapshot annotationSnapshot) {
        if (annotationSnapshot == null || annotationSnapshot.getChatSummary() == null) {
            return "";
        }
        return annotationSnapshot.getChatSummary().getSummary();
    }

    /**
     * 仅记录文本长度，避免 trace 写入完整 summary 或 buffer。
     */
    private int safeLength(String value) {
        return value == null ? 0 : value.length();
    }
}
