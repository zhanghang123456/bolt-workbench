package com.bolt.workbench.backend.modules.context.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.context.contract.dto.WorkspaceFileInputDto;
import com.bolt.workbench.backend.modules.context.domain.CodeContextBuffer;
import com.bolt.workbench.backend.modules.context.domain.ContextMessage;
import com.bolt.workbench.backend.modules.context.domain.ContextMessageRole;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileIndex;
import com.bolt.workbench.backend.modules.context.infrastructure.llm.ContextPromptTemplateIds;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

class FileContextSelectionApplicationServiceTest {

    private final ContextProperties contextProperties = new ContextProperties();
    private final PromptTemplateApplicationService promptTemplateApplicationService =
            Mockito.mock(PromptTemplateApplicationService.class);
    private final LlmFileContextSelector llmFileContextSelector = Mockito.mock(LlmFileContextSelector.class);
    private final FileContextSelectionApplicationService service = new FileContextSelectionApplicationService(
            contextProperties,
            promptTemplateApplicationService,
            llmFileContextSelector,
            new UpdateContextBufferResponseParser(),
            new BoltArtifactContextRenderer(),
            new WorkspacePathNormalizer());

    @Test
    void shouldSelectRelativeAndAbsolutePathsAndRenderLegacyBuffer() {
        when(promptTemplateApplicationService.render(eq(ContextPromptTemplateIds.FILE_SELECTION), any()))
                .thenReturn("selection-system");
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.FILE_SELECTION))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.FILE_SELECTION, PromptTemplateType.SYSTEM, "selection-system", "in-memory-current"));
        when(llmFileContextSelector.select(any(), eq("selection-system"), any()))
                .thenReturn(LlmExecutionResult.builder()
                        .text("""
                                <updateContextBuffer>
                                    <excludeFile path="/home/project/src/Old.tsx"/>
                                    <includeFile path="src/New.tsx"/>
                                    <includeFile path="/home/project/src/App.tsx"/>
                                    <includeFile path="/home/project/missing.tsx"/>
                                </updateContextBuffer>
                                """)
                        .usage(new LlmUsage(1, 2, 3))
                        .build());

        FileContextSelectionResult result = service.select(FileContextSelectionCommand.builder()
                .workspaceFileIndex(workspaceFileIndex())
                .summary("summary")
                .currentCodeContextBuffer(new CodeContextBuffer(List.of("src/Old.tsx")))
                .sanitizedMessages(List.of(userMessage("请修改 App 和 New 文件")))
                .build());

        assertThat(result.getSelectedRelativePaths()).containsExactly("src/New.tsx", "src/App.tsx");
        assertThat(result.getSelectedFiles()).hasSize(2);
        assertThat(result.getRenderedContextBuffer()).contains("<boltArtifact id=\"code-content\" title=\"Code Content\" >");
        assertThat(result.getRenderedContextBuffer()).contains("filePath=\"src/New.tsx\"");
        assertThat(result.getRenderedContextBuffer()).contains("filePath=\"src/App.tsx\"");
        assertThat(result.getRenderedContextBuffer()).doesNotContain("/home/project/src/App.tsx");
        assertThat(result.getUsage().getTotalTokens()).isEqualTo(3);
        assertThat(result.getPromptTemplateVersion()).isEqualTo("in-memory-current");
    }

    @Test
    void shouldDegradeToEmptySelectionWhenStrictModeDisabled() {
        contextProperties.setStrictFileSelection(false);
        when(promptTemplateApplicationService.render(eq(ContextPromptTemplateIds.FILE_SELECTION), any()))
                .thenReturn("selection-system");
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.FILE_SELECTION))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.FILE_SELECTION, PromptTemplateType.SYSTEM, "selection-system", "in-memory-current"));
        when(llmFileContextSelector.select(any(), eq("selection-system"), any()))
                .thenReturn(LlmExecutionResult.builder()
                        .text("<updateContextBuffer><includeFile path=\"missing.tsx\"/></updateContextBuffer>")
                        .build());

        FileContextSelectionResult result = service.select(FileContextSelectionCommand.builder()
                .workspaceFileIndex(workspaceFileIndex())
                .summary("summary")
                .sanitizedMessages(List.of(userMessage("只看不存在文件")))
                .build());

        assertThat(result.getSelectedRelativePaths()).isEmpty();
        assertThat(result.getRenderedContextBuffer()).contains("<boltArtifact id=\"code-content\" title=\"Code Content\" >");
    }

    @Test
    void shouldFailWhenStrictModeEnabledAndNoValidFilesSelected() {
        contextProperties.setStrictFileSelection(true);
        when(promptTemplateApplicationService.render(eq(ContextPromptTemplateIds.FILE_SELECTION), any()))
                .thenReturn("selection-system");
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.FILE_SELECTION))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.FILE_SELECTION, PromptTemplateType.SYSTEM, "selection-system", "in-memory-current"));
        when(llmFileContextSelector.select(any(), eq("selection-system"), any()))
                .thenReturn(LlmExecutionResult.builder()
                        .text("<updateContextBuffer><includeFile path=\"missing.tsx\"/></updateContextBuffer>")
                        .build());

        assertThatThrownBy(() -> service.select(FileContextSelectionCommand.builder()
                        .workspaceFileIndex(workspaceFileIndex())
                        .summary("summary")
                        .sanitizedMessages(List.of(userMessage("只看不存在文件")))
                        .build()))
                .isInstanceOf(BizException.class)
                .hasMessage("Context file selection returned no valid files");
    }

    @Test
    void shouldLimitSelectedFilesToConfiguredMaxContextFiles() {
        contextProperties.setMaxContextFiles(1);
        when(promptTemplateApplicationService.render(eq(ContextPromptTemplateIds.FILE_SELECTION), any()))
                .thenReturn("selection-system");
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.FILE_SELECTION))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.FILE_SELECTION, PromptTemplateType.SYSTEM, "selection-system", "in-memory-current"));
        when(llmFileContextSelector.select(any(), eq("selection-system"), any()))
                .thenReturn(LlmExecutionResult.builder()
                        .text("""
                                <updateContextBuffer>
                                    <includeFile path="src/App.tsx"/>
                                    <includeFile path="src/New.tsx"/>
                                </updateContextBuffer>
                                """)
                        .build());

        FileContextSelectionResult result = service.select(FileContextSelectionCommand.builder()
                .workspaceFileIndex(workspaceFileIndex())
                .summary("summary")
                .sanitizedMessages(List.of(userMessage("选两个文件")))
                .build());

        assertThat(result.getSelectedRelativePaths()).containsExactly("src/App.tsx");
    }

    @Test
    void shouldRenderPromptWithAvailableAbsolutePathsAndCurrentBuffer() {
        when(promptTemplateApplicationService.render(eq(ContextPromptTemplateIds.FILE_SELECTION), any()))
                .thenReturn("selection-system");
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.FILE_SELECTION))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.FILE_SELECTION, PromptTemplateType.SYSTEM, "selection-system", "in-memory-current"));
        when(llmFileContextSelector.select(any(), eq("selection-system"), any()))
                .thenReturn(LlmExecutionResult.builder()
                        .text("<updateContextBuffer><includeFile path=\"src/App.tsx\"/></updateContextBuffer>")
                        .build());

        service.select(FileContextSelectionCommand.builder()
                .workspaceFileIndex(workspaceFileIndex())
                .summary("summary")
                .currentCodeContextBuffer(new CodeContextBuffer(List.of("src/Old.tsx")))
                .sanitizedMessages(List.of(userMessage("选 App")))
                .build());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> variablesCaptor = ArgumentCaptor.forClass((Class<Map<String, Object>>) (Class<?>) Map.class);
        verify(promptTemplateApplicationService).render(eq(ContextPromptTemplateIds.FILE_SELECTION), variablesCaptor.capture());
        assertThat((String) variablesCaptor.getValue().get("availableFilePaths")).contains("/home/project/src/App.tsx");
        assertThat((String) variablesCaptor.getValue().get("currentContextBuffer")).contains("filePath=\"src/Old.tsx\"");
    }

    private WorkspaceFileIndex workspaceFileIndex() {
        Map<String, WorkspaceFileInputDto> files = new LinkedHashMap<>();
        files.put("/home/project/src/Old.tsx", new WorkspaceFileInputDto("file", "old", false, false, null));
        files.put("/home/project/src/App.tsx", new WorkspaceFileInputDto("file", "app", false, false, null));
        files.put("/home/project/src/New.tsx", new WorkspaceFileInputDto("file", "new", false, false, null));
        ContextProperties properties = new ContextProperties();
        WorkspaceFileIndexBuilder builder = new WorkspaceFileIndexBuilder(
                properties,
                new WorkspaceFileMapMapper(new WorkspacePathNormalizer()));
        return builder.build(files);
    }

    private ContextMessage userMessage(String content) {
        return new ContextMessage("user-1", ContextMessageRole.USER, content, List.of());
    }
}
