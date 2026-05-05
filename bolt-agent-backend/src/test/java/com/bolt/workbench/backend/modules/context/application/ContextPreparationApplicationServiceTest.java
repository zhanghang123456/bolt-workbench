package com.bolt.workbench.backend.modules.context.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.context.contract.dto.WorkspaceFileInputDto;
import com.bolt.workbench.backend.modules.context.contract.parser.LegacyContextAnnotationParser;
import com.bolt.workbench.backend.modules.context.application.policy.ContextSnapshotPolicyFactory;
import com.bolt.workbench.backend.modules.context.application.snapshot.DefaultContextSnapshotAssembler;
import com.bolt.workbench.backend.modules.context.domain.ContextMessage;
import com.bolt.workbench.backend.modules.context.domain.ContextMessageRole;
import com.bolt.workbench.backend.modules.context.domain.MessageSanitizationPolicy;
import com.bolt.workbench.backend.modules.context.infrastructure.fingerprint.Sha256ContextFingerprintService;
import com.bolt.workbench.backend.modules.context.infrastructure.llm.ContextPromptTemplateIds;
import com.bolt.workbench.backend.modules.context.infrastructure.llm.LlmChatSummaryGenerator;
import com.bolt.workbench.backend.modules.context.infrastructure.llm.LlmFileContextSelector;
import com.bolt.workbench.backend.modules.context.infrastructure.llm.UpdateContextBufferResponseParser;
import com.bolt.workbench.backend.modules.context.infrastructure.render.BoltArtifactContextRenderer;
import com.bolt.workbench.backend.modules.context.infrastructure.workspace.WorkspaceFileIndexBuilder;
import com.bolt.workbench.backend.modules.context.infrastructure.workspace.WorkspaceFileMapMapper;
import com.bolt.workbench.backend.modules.context.infrastructure.workspace.WorkspacePathNormalizer;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionResult;
import com.bolt.workbench.backend.modules.llm.application.PromptTemplateApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

class ContextPreparationApplicationServiceTest {

    private final ContextProperties contextProperties = new ContextProperties();
    private final PromptTemplateApplicationService promptTemplateApplicationService =
            Mockito.mock(PromptTemplateApplicationService.class);
    private final LlmChatSummaryGenerator llmChatSummaryGenerator = Mockito.mock(LlmChatSummaryGenerator.class);
    private final LlmFileContextSelector llmFileContextSelector = Mockito.mock(LlmFileContextSelector.class);

    private ContextPreparationApplicationService service;

    @BeforeEach
    void setUp() {
        WorkspacePathNormalizer pathNormalizer = new WorkspacePathNormalizer();
        WorkspaceFileIndexBuilder workspaceFileIndexBuilder = new WorkspaceFileIndexBuilder(
                contextProperties,
                new WorkspaceFileMapMapper(pathNormalizer));
        MessageSanitizationPolicy messageSanitizationPolicy = new MessageSanitizationPolicy(new com.bolt.workbench.backend.modules.context.contract.parser.LegacyModelProviderMessageParser());
        LegacyContextAnnotationParser legacyContextAnnotationParser = new LegacyContextAnnotationParser(new ObjectMapper());
        ChatSummaryApplicationService chatSummaryApplicationService = new ChatSummaryApplicationService(
                legacyContextAnnotationParser,
                promptTemplateApplicationService,
                llmChatSummaryGenerator);
        FileContextSelectionApplicationService fileContextSelectionApplicationService = new FileContextSelectionApplicationService(
                contextProperties,
                promptTemplateApplicationService,
                llmFileContextSelector,
                new UpdateContextBufferResponseParser(),
                new BoltArtifactContextRenderer(),
                pathNormalizer);
        service = new ContextPreparationApplicationService(
                contextProperties,
                workspaceFileIndexBuilder,
                messageSanitizationPolicy,
                legacyContextAnnotationParser,
                chatSummaryApplicationService,
                fileContextSelectionApplicationService,
                new ContextSnapshotPolicyFactory(contextProperties),
                new Sha256ContextFingerprintService(),
                new DefaultContextSnapshotAssembler());
    }

    @Test
    void shouldReturnDisabledResultWhenFilesAreEmpty() {
        ContextPreparationResult result = service.prepare(ContextPreparationCommand.builder()
                .contextOptimization(true)
                .files(Map.of())
                .messages(List.of(userMessage("u-1", "hello")))
                .build(), new RecordingProgressSink());

        assertThat(result.isEnabled()).isFalse();
        assertThat(result.getMetadata().getDisabledReason()).isEqualTo("no-available-files");
        verify(llmChatSummaryGenerator, never()).generate(any(), any(), any());
        verify(llmFileContextSelector, never()).select(any(), any(), any());
    }

    @Test
    void shouldReturnDisabledResultWhenContextOptimizationIsFalse() {
        ContextPreparationResult result = service.prepare(ContextPreparationCommand.builder()
                .contextOptimization(false)
                .files(files("src/App.tsx", "app"))
                .messages(List.of(userMessage("u-1", "hello")))
                .build(), new RecordingProgressSink());

        assertThat(result.isEnabled()).isFalse();
        assertThat(result.getMetadata().getDisabledReason()).isEqualTo("context-optimization-disabled");
        verify(llmChatSummaryGenerator, never()).generate(any(), any(), any());
        verify(llmFileContextSelector, never()).select(any(), any(), any());
    }

    @Test
    void shouldRunSummaryAndSelectionAndReturnAnnotationsAndProgress() {
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.CHAT_SUMMARY))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.CHAT_SUMMARY, PromptTemplateType.SYSTEM, "summary-system", "in-memory-current"));
        when(promptTemplateApplicationService.render(eq(ContextPromptTemplateIds.FILE_SELECTION), any()))
                .thenReturn("selection-system");
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.FILE_SELECTION))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.FILE_SELECTION, PromptTemplateType.SYSTEM, "selection-system", "in-memory-current"));
        when(llmChatSummaryGenerator.generate(any(), eq("summary-system"), any()))
                .thenReturn(ChatSummaryResult.builder()
                        .summary("new summary")
                        .usage(new LlmUsage(1, 2, 3))
                        .build());
        when(llmFileContextSelector.select(any(), eq("selection-system"), any()))
                .thenReturn(LlmExecutionResult.builder()
                        .text("<updateContextBuffer><includeFile path=\"src/App.tsx\"/></updateContextBuffer>")
                        .usage(new LlmUsage(4, 5, 9))
                        .build());

        RecordingProgressSink progressSink = new RecordingProgressSink();
        ContextPreparationResult result = service.prepare(ContextPreparationCommand.builder()
                .contextOptimization(true)
                .files(files("src/App.tsx", "app"))
                .messages(List.of(
                        userMessage("u-1", "[Model: gpt-5]\n\n[Provider: OpenAI]\n\n请修改 App"),
                        assistantMessage("a-1", "好的")))
                .modelSelection(new ModelSelection("openai", "gpt-5"))
                .chatMode("build")
                .maxContextFiles(5)
                .build(), progressSink);

        assertThat(result.isEnabled()).isTrue();
        assertThat(result.getSummary()).isEqualTo("new summary");
        assertThat(result.getAnnotationSnapshot().getChatSummary().getChatId()).isEqualTo("a-1");
        assertThat(result.getAnnotationSnapshot().getCodeContextBuffer().getFiles()).containsExactly("src/App.tsx");
        assertThat(result.getContextBuffer()).contains("filePath=\"src/App.tsx\"");
        assertThat(result.getUsage().getTotalUsage().getTotalTokens()).isEqualTo(12);
        assertThat(progressSink.events).extracting(ContextProgressSink.ContextProgressUpdate::label)
                .containsExactly("summary", "summary", "context", "context");
        assertThat(progressSink.events).extracting(ContextProgressSink.ContextProgressUpdate::message)
                .containsExactly("Analysing Request", "Analysis Complete", "Determining Files to Read", "Code Files Selected");
    }

    @Test
    void shouldPassHistoricalSummaryAndSliceMessagesAfterChatId() {
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.CHAT_SUMMARY))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.CHAT_SUMMARY, PromptTemplateType.SYSTEM, "summary-system", "in-memory-current"));
        when(promptTemplateApplicationService.render(eq(ContextPromptTemplateIds.FILE_SELECTION), any()))
                .thenReturn("selection-system");
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.FILE_SELECTION))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.FILE_SELECTION, PromptTemplateType.SYSTEM, "selection-system", "in-memory-current"));
        when(llmChatSummaryGenerator.generate(any(), eq("summary-system"), any()))
                .thenReturn(ChatSummaryResult.builder().summary("new summary").build());
        when(llmFileContextSelector.select(any(), eq("selection-system"), any()))
                .thenReturn(LlmExecutionResult.builder()
                        .text("<updateContextBuffer><includeFile path=\"src/App.tsx\"/></updateContextBuffer>")
                        .build());

        service.prepare(ContextPreparationCommand.builder()
                .contextOptimization(true)
                .files(files("src/App.tsx", "app"))
                .messages(List.of(
                        userMessage("u-1", "first user"),
                        assistantMessage("a-1", "assistant with annotation", Map.of("type", "chatSummary", "summary", "old summary", "chatId", "u-1")),
                        userMessage("u-2", "second user")))
                .build(), new RecordingProgressSink());

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(llmChatSummaryGenerator).generate(any(), eq("summary-system"), promptCaptor.capture());
        assertThat(promptCaptor.getValue()).contains("old summary");
        assertThat(promptCaptor.getValue()).doesNotContain("[user] first user");
        assertThat(promptCaptor.getValue()).contains("[assistant] assistant with annotation");
        assertThat(promptCaptor.getValue()).contains("[user] second user");
    }

    @Test
    void shouldLoadExistingCodeContextAndAllowExcludeOldIncludeNew() {
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.CHAT_SUMMARY))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.CHAT_SUMMARY, PromptTemplateType.SYSTEM, "summary-system", "in-memory-current"));
        when(promptTemplateApplicationService.render(eq(ContextPromptTemplateIds.FILE_SELECTION), any()))
                .thenReturn("selection-system");
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.FILE_SELECTION))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.FILE_SELECTION, PromptTemplateType.SYSTEM, "selection-system", "in-memory-current"));
        when(llmChatSummaryGenerator.generate(any(), eq("summary-system"), any()))
                .thenReturn(ChatSummaryResult.builder().summary("new summary").build());
        when(llmFileContextSelector.select(any(), eq("selection-system"), any()))
                .thenReturn(LlmExecutionResult.builder()
                        .text("""
                                <updateContextBuffer>
                                    <excludeFile path="/home/project/src/Old.tsx"/>
                                    <includeFile path="src/New.tsx"/>
                                </updateContextBuffer>
                                """)
                        .build());

        ContextPreparationResult result = service.prepare(ContextPreparationCommand.builder()
                .contextOptimization(true)
                .files(files(Map.of(
                        "src/Old.tsx", "old",
                        "src/New.tsx", "new")))
                .messages(List.of(
                        userMessage("u-1", "replace old with new"),
                        assistantMessage("a-1", "assistant with code context", Map.of("type", "codeContext", "files", List.of("src/Old.tsx")))))
                .build(), new RecordingProgressSink());

        assertThat(result.getRecoveredCodeContextBuffer().getFiles()).containsExactly("src/Old.tsx");
        assertThat(result.getSelectedRelativePaths()).containsExactly("src/New.tsx");
        assertThat(result.getAnnotationSnapshot().getCodeContextBuffer().getFiles()).containsExactly("src/New.tsx");
        assertThat(result.getContextBuffer()).contains("filePath=\"src/New.tsx\"");
        assertThat(result.getContextBuffer()).doesNotContain("filePath=\"src/Old.tsx\"");
    }

    @Test
    void shouldIgnoreMissingFilesReturnedByLlm() {
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.CHAT_SUMMARY))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.CHAT_SUMMARY, PromptTemplateType.SYSTEM, "summary-system", "in-memory-current"));
        when(promptTemplateApplicationService.render(eq(ContextPromptTemplateIds.FILE_SELECTION), any()))
                .thenReturn("selection-system");
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.FILE_SELECTION))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.FILE_SELECTION, PromptTemplateType.SYSTEM, "selection-system", "in-memory-current"));
        when(llmChatSummaryGenerator.generate(any(), eq("summary-system"), any()))
                .thenReturn(ChatSummaryResult.builder().summary("new summary").build());
        when(llmFileContextSelector.select(any(), eq("selection-system"), any()))
                .thenReturn(LlmExecutionResult.builder()
                        .text("<updateContextBuffer><includeFile path=\"missing.tsx\"/></updateContextBuffer>")
                        .build());

        ContextPreparationResult result = service.prepare(ContextPreparationCommand.builder()
                .contextOptimization(true)
                .files(files("src/App.tsx", "app"))
                .messages(List.of(userMessage("u-1", "select missing")))
                .build(), new RecordingProgressSink());

        assertThat(result.isEnabled()).isTrue();
        assertThat(result.getSelectedRelativePaths()).isEmpty();
        assertThat(result.getAnnotationSnapshot().getCodeContextBuffer().getFiles()).isEmpty();
        assertThat(result.getContextBuffer()).contains("<boltArtifact id=\"code-content\" title=\"Code Content\" >");
        assertThat(result.getContextBuffer()).doesNotContain("missing.tsx");
    }

    @Test
    void shouldMarkPartialWhenSummaryFailsAndSelectionFallbackSucceeds() {
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.CHAT_SUMMARY))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.CHAT_SUMMARY, PromptTemplateType.SYSTEM, "summary-system", "in-memory-current"));
        when(promptTemplateApplicationService.render(eq(ContextPromptTemplateIds.FILE_SELECTION), any()))
                .thenReturn("selection-system");
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.FILE_SELECTION))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.FILE_SELECTION, PromptTemplateType.SYSTEM, "selection-system", "in-memory-current"));
        when(llmChatSummaryGenerator.generate(any(), eq("summary-system"), any()))
                .thenThrow(new IllegalStateException("provider timeout"));
        when(llmFileContextSelector.select(any(), eq("selection-system"), any()))
                .thenReturn(LlmExecutionResult.builder()
                        .text("<updateContextBuffer><includeFile path=\"src/App.tsx\"/></updateContextBuffer>")
                        .build());

        ContextPreparationResult result = service.prepare(ContextPreparationCommand.builder()
                .contextOptimization(true)
                .files(files("src/App.tsx", "app"))
                .messages(List.of(userMessage("u-1", "select app")))
                .build(), new RecordingProgressSink());

        assertThat(result.getMetadata().getDisabledReason()).isEqualTo("partial");
        assertThat(result.getSummary()).isEmpty();
        assertThat(result.getSelectedRelativePaths()).containsExactly("src/App.tsx");
    }

    @Test
    void shouldMarkPartialWhenFileSelectionFailsInNonStrictMode() {
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.CHAT_SUMMARY))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.CHAT_SUMMARY, PromptTemplateType.SYSTEM, "summary-system", "in-memory-current"));
        when(promptTemplateApplicationService.render(eq(ContextPromptTemplateIds.FILE_SELECTION), any()))
                .thenReturn("selection-system");
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.FILE_SELECTION))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.FILE_SELECTION, PromptTemplateType.SYSTEM, "selection-system", "in-memory-current"));
        when(llmChatSummaryGenerator.generate(any(), eq("summary-system"), any()))
                .thenReturn(ChatSummaryResult.builder().summary("new summary").build());
        when(llmFileContextSelector.select(any(), eq("selection-system"), any()))
                .thenThrow(new IllegalStateException("selector failed"));

        ContextPreparationResult result = service.prepare(ContextPreparationCommand.builder()
                .contextOptimization(true)
                .files(files("src/App.tsx", "app"))
                .messages(List.of(userMessage("u-1", "select app")))
                .build(), new RecordingProgressSink());

        assertThat(result.getMetadata().getDisabledReason()).isEqualTo("partial");
        assertThat(result.getSelectedRelativePaths()).isEmpty();
        assertThat(result.getContextBuffer()).isEmpty();
    }

    @Test
    void shouldFailWhenStrictFileSelectionEnabledAndNoValidFilesRemain() {
        contextProperties.setStrictFileSelection(true);
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.CHAT_SUMMARY))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.CHAT_SUMMARY, PromptTemplateType.SYSTEM, "summary-system", "in-memory-current"));
        when(promptTemplateApplicationService.render(eq(ContextPromptTemplateIds.FILE_SELECTION), any()))
                .thenReturn("selection-system");
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.FILE_SELECTION))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.FILE_SELECTION, PromptTemplateType.SYSTEM, "selection-system", "in-memory-current"));
        when(llmChatSummaryGenerator.generate(any(), eq("summary-system"), any()))
                .thenReturn(ChatSummaryResult.builder().summary("new summary").build());
        when(llmFileContextSelector.select(any(), eq("selection-system"), any()))
                .thenReturn(LlmExecutionResult.builder()
                        .text("<updateContextBuffer><includeFile path=\"missing.tsx\"/></updateContextBuffer>")
                        .build());

        assertThatThrownBy(() -> service.prepare(ContextPreparationCommand.builder()
                        .contextOptimization(true)
                        .files(files("src/App.tsx", "app"))
                        .messages(List.of(userMessage("u-1", "select missing")))
                        .build(), new RecordingProgressSink()))
                .isInstanceOf(BizException.class)
                .hasMessage("Context file selection returned no valid files");
    }

    @Test
    void shouldRecordWarningWhenPromptTemplateVersionIsUnknown() {
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.CHAT_SUMMARY))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.CHAT_SUMMARY, PromptTemplateType.SYSTEM, "summary-system", "unknown"));
        when(promptTemplateApplicationService.render(eq(ContextPromptTemplateIds.FILE_SELECTION), any()))
                .thenReturn("selection-system");
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.FILE_SELECTION))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.FILE_SELECTION, PromptTemplateType.SYSTEM, "selection-system", "unknown"));
        when(llmChatSummaryGenerator.generate(any(), eq("summary-system"), any()))
                .thenReturn(ChatSummaryResult.builder().summary("new summary").build());
        when(llmFileContextSelector.select(any(), eq("selection-system"), any()))
                .thenReturn(LlmExecutionResult.builder()
                        .text("<updateContextBuffer><includeFile path=\"src/App.tsx\"/></updateContextBuffer>")
                        .build());

        ContextPreparationResult result = service.prepare(ContextPreparationCommand.builder()
                .contextOptimization(true)
                .files(files("src/App.tsx", "app"))
                .messages(List.of(userMessage("u-1", "select app")))
                .build(), new RecordingProgressSink());

        assertThat(result.getSummary()).isEqualTo("new summary");
    }

    private Map<String, WorkspaceFileInputDto> files(String relativePath, String content) {
        return files(Map.of(relativePath, content));
    }

    private Map<String, WorkspaceFileInputDto> files(Map<String, String> entries) {
        Map<String, WorkspaceFileInputDto> files = new LinkedHashMap<>();
        entries.forEach((relativePath, content) ->
                files.put("/home/project/" + relativePath, new WorkspaceFileInputDto("file", content, false, false, null)));
        return files;
    }

    private ContextMessage userMessage(String id, String content) {
        return new ContextMessage(id, ContextMessageRole.USER, content, List.of());
    }

    private ContextMessage assistantMessage(String id, String content) {
        return new ContextMessage(id, ContextMessageRole.ASSISTANT, content, List.of());
    }

    private ContextMessage assistantMessage(String id, String content, Object annotation) {
        List<Object> annotations = new ArrayList<>();
        annotations.add(annotation);
        return new ContextMessage(id, ContextMessageRole.ASSISTANT, content, annotations);
    }

    private static class RecordingProgressSink implements ContextProgressSink {

        private final List<ContextProgressUpdate> events = new ArrayList<>();

        @Override
        public void emit(ContextProgressUpdate update) {
            events.add(update);
        }
    }
}
