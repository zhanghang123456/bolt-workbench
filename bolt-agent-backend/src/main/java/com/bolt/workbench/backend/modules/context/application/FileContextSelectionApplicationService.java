package com.bolt.workbench.backend.modules.context.application;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.modules.context.domain.CodeContextBuffer;
import com.bolt.workbench.backend.modules.context.domain.ContextMessage;
import com.bolt.workbench.backend.modules.context.domain.ContextMessageRole;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFile;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileIndex;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectionSource;
import com.bolt.workbench.backend.modules.context.application.selection.HeuristicFileSelectionCommand;
import com.bolt.workbench.backend.modules.context.application.selection.HeuristicFileSelectionService;
import com.bolt.workbench.backend.modules.context.infrastructure.llm.ContextPromptTemplateIds;
import com.bolt.workbench.backend.modules.context.infrastructure.llm.LlmFileContextSelector;
import com.bolt.workbench.backend.modules.context.infrastructure.llm.UpdateContextBufferResponseParser;
import com.bolt.workbench.backend.modules.context.infrastructure.render.ContextBufferRenderer;
import com.bolt.workbench.backend.modules.context.infrastructure.workspace.WorkspacePathNormalizer;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionResult;
import com.bolt.workbench.backend.modules.llm.application.PromptTemplateApplicationService;
import com.bolt.workbench.backend.modules.llm.application.prompt.LowRiskPromptAdapter;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderContext;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackService;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.domain.fallback.ProviderTaskFallbackOutcome;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 负责构造文件选择 prompt、解析 include/exclude 响应，并生成最终 context buffer。
 */
@Slf4j
@Service
public class FileContextSelectionApplicationService {

    private final ContextProperties contextProperties;
    private final PromptTemplateApplicationService promptTemplateApplicationService;
    private final LlmFileContextSelector llmFileContextSelector;
    private final UpdateContextBufferResponseParser updateContextBufferResponseParser;
    private final ContextBufferRenderer contextBufferRenderer;
    private final WorkspacePathNormalizer workspacePathNormalizer;
    private final LowRiskPromptAdapter lowRiskPromptAdapter;
    private final HeuristicFileSelectionService heuristicFileSelectionService;
    private final ProviderTaskFallbackService providerTaskFallbackService;

    @Autowired
    public FileContextSelectionApplicationService(
            ContextProperties contextProperties,
            PromptTemplateApplicationService promptTemplateApplicationService,
            LlmFileContextSelector llmFileContextSelector,
            UpdateContextBufferResponseParser updateContextBufferResponseParser,
            ContextBufferRenderer contextBufferRenderer,
            WorkspacePathNormalizer workspacePathNormalizer,
            LowRiskPromptAdapter lowRiskPromptAdapter,
            HeuristicFileSelectionService heuristicFileSelectionService,
            ProviderTaskFallbackService providerTaskFallbackService) {
        this.contextProperties = contextProperties;
        this.promptTemplateApplicationService = promptTemplateApplicationService;
        this.llmFileContextSelector = llmFileContextSelector;
        this.updateContextBufferResponseParser = updateContextBufferResponseParser;
        this.contextBufferRenderer = contextBufferRenderer;
        this.workspacePathNormalizer = workspacePathNormalizer;
        this.lowRiskPromptAdapter = lowRiskPromptAdapter;
        this.heuristicFileSelectionService = heuristicFileSelectionService;
        this.providerTaskFallbackService = providerTaskFallbackService;
    }

    public FileContextSelectionApplicationService(
            ContextProperties contextProperties,
            PromptTemplateApplicationService promptTemplateApplicationService,
            LlmFileContextSelector llmFileContextSelector,
            UpdateContextBufferResponseParser updateContextBufferResponseParser,
            ContextBufferRenderer contextBufferRenderer,
            WorkspacePathNormalizer workspacePathNormalizer) {
        this(contextProperties, promptTemplateApplicationService, llmFileContextSelector, updateContextBufferResponseParser, contextBufferRenderer, workspacePathNormalizer, null, null, null);
    }

    /**
     * 先恢复当前 buffer，再应用 include/exclude 更新规则，最后输出 relative path 与渲染结果。
     */
    public FileContextSelectionResult select(FileContextSelectionCommand command) {
        WorkspaceFileIndex workspaceFileIndex = command.getWorkspaceFileIndex();
        List<String> currentRelativePaths = resolveCurrentRelativePaths(command.getCurrentCodeContextBuffer(), workspaceFileIndex);
        String currentContextBuffer = renderContextBuffer(resolveFiles(workspaceFileIndex, currentRelativePaths));
        PromptTemplate promptTemplate = promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.FILE_SELECTION);
        Map<String, Object> promptVariables = Map.of(
                "availableFilePaths", renderAvailableFilePaths(workspaceFileIndex),
                "currentContextBuffer", currentContextBuffer);
        String systemPrompt = renderSystemPrompt(command, promptVariables);
        String userPrompt = buildUserPrompt(command);

        LlmExecutionResult llmExecutionResult = null;
        List<String> selectedRelativePaths;
        ContextSelectionSource selectionSource = ContextSelectionSource.LLM_SELECTOR;
        try {
            llmExecutionResult = llmFileContextSelector.select(command, systemPrompt, userPrompt);
            UpdateContextBufferResponseParser.ParsedUpdateContextBuffer parsedResponse =
                    updateContextBufferResponseParser.parse(llmExecutionResult.getText());
            selectedRelativePaths = applySelectionRules(
                    workspaceFileIndex,
                    currentRelativePaths,
                    parsedResponse.includePaths(),
                    parsedResponse.excludePaths(),
                    command.getMaxContextFiles());
        } catch (RuntimeException exception) {
            if (heuristicFileSelectionService == null) {
                throw exception;
            }
            selectedRelativePaths = heuristicSelect(command);
            selectionSource = ContextSelectionSource.HEURISTIC_FALLBACK;
            recordHeuristicFallback(command, exception, backupSelection(exception), selectedRelativePaths.size());
        }

        FileContextSelectionResult result = buildResult(workspaceFileIndex, selectedRelativePaths, llmExecutionResult, selectionSource);
        result.setPromptTemplateId(ContextPromptTemplateIds.FILE_SELECTION.value());
        result.setPromptTemplateVersion(resolveTemplateVersion(promptTemplate));
        return result;
    }

    private String renderSystemPrompt(FileContextSelectionCommand command, Map<String, Object> promptVariables) {
        if (lowRiskPromptAdapter == null) {
            return promptTemplateApplicationService.render(ContextPromptTemplateIds.FILE_SELECTION, promptVariables);
        }
        PromptRenderContext context = PromptRenderContext.builder()
                .traceId(command.getRequestContext() == null ? null : command.getRequestContext().getTraceId())
                .runId(command.getRequestContext() == null ? null : command.getRequestContext().getRequestId())
                .conversationId(command.getRequestContext() == null ? null : command.getRequestContext().getConversationId())
                .provider(command.getProviderName())
                .model(command.getModelSelection() == null ? null : command.getModelSelection().getModel())
                .chatMode("file-selection")
                .environment("default")
                .build();
        return lowRiskPromptAdapter.render(
                ContextPromptTemplateIds.FILE_SELECTION,
                PromptTemplateType.CONTEXT_FILE_SELECTION,
                context,
                promptVariables,
                () -> promptTemplateApplicationService.render(ContextPromptTemplateIds.FILE_SELECTION, promptVariables)).getContent();
    }

    /**
     * 模板版本缺失时返回 unknown，由上层负责 warning 记录与降级处理。
     */
    private String resolveTemplateVersion(PromptTemplate promptTemplate) {
        if (promptTemplate == null || promptTemplate.getVersion() == null || promptTemplate.getVersion().isBlank()) {
            return "unknown";
        }
        return promptTemplate.getVersion();
    }

    /**
     * 统一处理路径归一化、重复去重、最大文件数限制与严格/降级分支。
     */
    private List<String> applySelectionRules(
            WorkspaceFileIndex workspaceFileIndex,
            List<String> currentRelativePaths,
            List<String> includePaths,
            List<String> excludePaths,
            Integer overrideMaxContextFiles) {
        LinkedHashSet<String> selectedRelativePaths = new LinkedHashSet<>(currentRelativePaths);
        int maxContextFiles = resolveMaxContextFiles(overrideMaxContextFiles);
        for (String excludePath : excludePaths) {
            normalizeToRelativePath(excludePath).ifPresent(selectedRelativePaths::remove);
        }

        for (String includePath : includePaths) {
            if (selectedRelativePaths.size() >= maxContextFiles) {
                log.warn("Context buffer already reached maxContextFiles={}, skipping include path={}",
                        maxContextFiles,
                        includePath);
                continue;
            }

            java.util.Optional<String> normalizedRelativePath = normalizeToRelativePath(includePath);
            if (normalizedRelativePath.isEmpty()) {
                continue;
            }
            String relativePath = normalizedRelativePath.get();

            if (selectedRelativePaths.contains(relativePath)) {
                continue;
            }
            if (workspaceFileIndex.findAvailableByRelativePath(relativePath).isEmpty()) {
                log.warn("Ignoring file selection path not present in workspace index: {}", includePath);
                continue;
            }

            selectedRelativePaths.add(relativePath);
        }

        return enforceMaxContextFiles(selectedRelativePaths, overrideMaxContextFiles);
    }

    /**
     * 统一根据最终 relative path 列表装配结果对象，避免 annotation 层再重复查索引。
     */
    private FileContextSelectionResult buildResult(
            WorkspaceFileIndex workspaceFileIndex,
            List<String> selectedRelativePaths,
            LlmExecutionResult llmExecutionResult,
            ContextSelectionSource selectionSource) {
        List<WorkspaceFile> selectedFiles = resolveFiles(workspaceFileIndex, selectedRelativePaths);
        if (selectedFiles.isEmpty()) {
            if (contextProperties.isStrictFileSelection()) {
                throw new InvalidRequestException("Context file selection returned no valid files");
            }
            return FileContextSelectionResult.builder()
                    .selectedFiles(List.of())
                    .selectedRelativePaths(List.of())
                    .renderedContextBuffer(renderContextBuffer(List.of()))
                    .usage(llmExecutionResult == null ? null : llmExecutionResult.getUsage())
                    .selectionSource(selectionSource)
                    .build();
        }

        return FileContextSelectionResult.builder()
                .selectedFiles(selectedFiles)
                .selectedRelativePaths(selectedRelativePaths)
                .renderedContextBuffer(renderContextBuffer(selectedFiles))
                .usage(llmExecutionResult == null ? null : llmExecutionResult.getUsage())
                .selectionSource(selectionSource)
                .build();
    }

    /**
     * 主备选择均失败后使用启发式选择，结果只来自 available 文件视图。
     */
    private List<String> heuristicSelect(FileContextSelectionCommand command) {
        return heuristicFileSelectionService.select(HeuristicFileSelectionCommand.builder()
                .workspaceFileIndex(command.getWorkspaceFileIndex())
                .currentCodeContextBuffer(command.getCurrentCodeContextBuffer())
                .sanitizedMessages(command.getSanitizedMessages())
                .maxContextFiles(command.getMaxContextFiles())
                .build());
    }

    private void recordHeuristicFallback(
            FileContextSelectionCommand command,
            RuntimeException exception,
            ModelSelection backupSelection,
            int selectedFileCount) {
        if (providerTaskFallbackService == null) {
            return;
        }
        providerTaskFallbackService.recordOutcome(
                command == null ? null : command.getRequestContext(),
                ProviderRuntimeUseCase.CONTEXT_FILE_SELECTION,
                null,
                command == null ? null : command.getModelSelection(),
                command == null ? null : command.getProviderName(),
                backupSelection,
                ProviderTaskFallbackOutcome.HEURISTIC_FILE_SELECTION_USED,
                providerTaskFallbackService.classify(exception),
                "heuristic-file-selection-used",
                Map.of("selectedFileCount", selectedFileCount));
    }

    private ModelSelection backupSelection(RuntimeException exception) {
        if (exception instanceof FileContextSelectionFallbackExhaustedException exhaustedException) {
            return exhaustedException.getBackupSelection();
        }
        return null;
    }

    /**
     * 统一包装 buffer 渲染异常，避免上层把渲染失败误判为选择失败。
     */
    private String renderContextBuffer(List<WorkspaceFile> selectedFiles) {
        try {
            return contextBufferRenderer.render(selectedFiles);
        } catch (RuntimeException exception) {
            throw new ContextBufferRenderException("Context buffer render failed", exception);
        }
    }

    /**
     * 对外部 path 文本做统一归一化，避免绝对/相对路径混用导致 include/exclude 失效。
     */
    private java.util.Optional<String> normalizeToRelativePath(String path) {
        if (path == null || path.isBlank()) {
            return java.util.Optional.empty();
        }
        try {
            return java.util.Optional.of(workspacePathNormalizer.toRelativePath(path));
        } catch (IllegalArgumentException exception) {
            log.warn("Ignoring invalid context file path: {}", path);
            return java.util.Optional.empty();
        }
    }

    /**
     * 最终结果再次按配置上限截断，保证即使旧 buffer 本身超限也不会越过 Context 模块约束。
     */
    private List<String> enforceMaxContextFiles(LinkedHashSet<String> selectedRelativePaths, Integer overrideMaxContextFiles) {
        int maxContextFiles = resolveMaxContextFiles(overrideMaxContextFiles);
        ArrayList<String> limitedPaths = new ArrayList<>(maxContextFiles);
        for (String selectedRelativePath : selectedRelativePaths) {
            if (limitedPaths.size() >= maxContextFiles) {
                break;
            }
            limitedPaths.add(selectedRelativePath);
        }
        return List.copyOf(limitedPaths);
    }

    /**
     * 优先使用调用方透传的限额，其次回退到模块默认配置，避免编排层无法覆盖单轮约束。
     */
    private int resolveMaxContextFiles(Integer overrideMaxContextFiles) {
        return overrideMaxContextFiles != null ? overrideMaxContextFiles : contextProperties.getMaxContextFiles();
    }

    /**
     * 恢复旧 codeContext 对应的当前文件集合，并自动丢弃索引中不存在的路径。
     */
    private List<String> resolveCurrentRelativePaths(CodeContextBuffer codeContextBuffer, WorkspaceFileIndex workspaceFileIndex) {
        if (codeContextBuffer == null || codeContextBuffer.getFiles() == null || codeContextBuffer.getFiles().isEmpty()) {
            return List.of();
        }

        ArrayList<String> currentRelativePaths = new ArrayList<>();
        for (String path : codeContextBuffer.getFiles()) {
            String relativePath = workspacePathNormalizer.toRelativePath(path);
            if (workspaceFileIndex.findAvailableByRelativePath(relativePath).isPresent()) {
                currentRelativePaths.add(relativePath);
            }
        }
        return List.copyOf(currentRelativePaths);
    }

    /**
     * 把索引里的 absolute path 列表渲染为旧 prompt 所需的 `- path` 形式。
     */
    private String renderAvailableFilePaths(WorkspaceFileIndex workspaceFileIndex) {
        return workspaceFileIndex.getAvailableAbsolutePaths().stream()
                .map(path -> "- " + path)
                .reduce((left, right) -> left + "\n" + right)
                .orElse("");
    }

    /**
     * 复刻旧 file selection user prompt，summary 与最后一条用户消息仍按旧语义注入。
     */
    private String buildUserPrompt(FileContextSelectionCommand command) {
        return """
                Here is the summary of the chat till now: %s

                Users Question: %s

                update the context buffer with the files that are relevant to the task from the list of files above.

                CRITICAL RULES:
                * Only include relevant files in the context buffer.
                * context buffer should not include any file that is not in the list of files above.
                * context buffer is extremlly expensive, so only include files that are absolutely necessary.
                * If no changes are needed, you can leave the response empty updateContextBuffer tag.
                * Only 5 files can be placed in the context buffer at a time.
                * if the buffer is full, you need to exclude files that is not needed and include files that is relevent.
                """.formatted(command.getSummary() == null ? "" : command.getSummary(), extractLastUserMessage(command.getSanitizedMessages()));
    }

    /**
     * 只抽取最后一条用户消息的文本内容，与旧 select-context.ts 的行为保持一致。
     */
    private String extractLastUserMessage(List<ContextMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            throw new InvalidRequestException("No user message found");
        }

        for (int index = messages.size() - 1; index >= 0; index--) {
            ContextMessage message = messages.get(index);
            if (message != null && message.getRole() == ContextMessageRole.USER) {
                Object content = message.getContent();
                if (content instanceof String textContent) {
                    return textContent;
                }
                if (content instanceof List<?> multiPartContent) {
                    for (Object item : multiPartContent) {
                        if (item instanceof Map<?, ?> map && "text".equals(map.get("type")) && map.get("text") instanceof String text) {
                            return text;
                        }
                    }
                }
                return String.valueOf(content);
            }
        }
        throw new InvalidRequestException("No user message found");
    }

    private List<WorkspaceFile> resolveFiles(WorkspaceFileIndex workspaceFileIndex, List<String> relativePaths) {
        ArrayList<WorkspaceFile> files = new ArrayList<>();
        for (String relativePath : relativePaths) {
            workspaceFileIndex.findAvailableByRelativePath(relativePath).ifPresent(files::add);
        }
        return List.copyOf(files);
    }
}
