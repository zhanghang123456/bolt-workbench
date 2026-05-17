package com.bolt.workbench.backend.modules.context.infrastructure.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.context.application.FileContextSelectionCommand;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionCommand;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionResult;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackProperties;
import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackRecordCommand;
import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackRecorder;
import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackService;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.domain.fallback.ProviderTaskFallbackOutcome;
import com.bolt.workbench.backend.modules.model.infrastructure.health.DefaultProviderFailureClassifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

class LlmFileContextSelectorTest {

    private final LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
    private final LlmFileContextSelector selector = new LlmFileContextSelector(llmCallApplicationService);

    @Test
    void shouldDelegateSelectionToNonStreamingLlmExecution() {
        when(llmCallApplicationService.execute(any(), org.mockito.ArgumentMatchers.eq(ProviderRuntimeUseCase.CONTEXT_FILE_SELECTION)))
                .thenReturn(LlmExecutionResult.builder().text("<updateContextBuffer/>").build());

        FileContextSelectionCommand command = FileContextSelectionCommand.builder()
                .requestContext(new RequestContext("trace-1", "req-1", null, null, null, Map.of(), Map.of()))
                .modelSelection(new ModelSelection("OpenAI", "gpt-4.1"))
                .providerName("OpenAI")
                .options(LlmExecutionOptions.builder().streamOutput(true).build())
                .sanitizedMessages(List.of())
                .build();

        selector.select(command, "selection-system", "selection-user");

        ArgumentCaptor<LlmExecutionCommand> commandCaptor = ArgumentCaptor.forClass(LlmExecutionCommand.class);
        verify(llmCallApplicationService).execute(commandCaptor.capture(), org.mockito.ArgumentMatchers.eq(ProviderRuntimeUseCase.CONTEXT_FILE_SELECTION));
        assertThat(commandCaptor.getValue().getPrompt().getSystem()).isEqualTo("selection-system");
        assertThat(commandCaptor.getValue().getPrompt().getMessages()).singleElement()
                .extracting("content")
                .isEqualTo("selection-user");
        assertThat(commandCaptor.getValue().getOptions().streamOutputEnabled()).isFalse();
        assertThat(commandCaptor.getValue().getOptions().getToolChoiceNone()).isTrue();
    }

    @Test
    void shouldUseBackupFileSelectionWhenPrimaryFails() {
        CapturingFallbackRecorder recorder = new CapturingFallbackRecorder();
        LlmFileContextSelector fallbackSelector = new LlmFileContextSelector(llmCallApplicationService, fallbackService(recorder));
        when(llmCallApplicationService.execute(any(), org.mockito.ArgumentMatchers.eq(ProviderRuntimeUseCase.CONTEXT_FILE_SELECTION)))
                .thenThrow(new IllegalStateException("primary timeout"))
                .thenReturn(LlmExecutionResult.builder()
                        .text("<updateContextBuffer><includeFile path=\"src/App.tsx\"/></updateContextBuffer>")
                        .build());

        LlmExecutionResult result = fallbackSelector.select(command(), "selection-system", "selection-user");

        ArgumentCaptor<LlmExecutionCommand> commandCaptor = ArgumentCaptor.forClass(LlmExecutionCommand.class);
        verify(llmCallApplicationService, Mockito.times(2))
                .execute(commandCaptor.capture(), org.mockito.ArgumentMatchers.eq(ProviderRuntimeUseCase.CONTEXT_FILE_SELECTION));
        assertThat(commandCaptor.getAllValues().get(1).getModelSelection().getProvider()).isEqualTo("Anthropic");
        assertThat(result.getText()).contains("src/App.tsx");
        assertThat(recorder.last().getOutcome()).isEqualTo(ProviderTaskFallbackOutcome.BACKUP_SUCCEEDED);
    }

    private FileContextSelectionCommand command() {
        return FileContextSelectionCommand.builder()
                .requestContext(new RequestContext("trace-1", "req-1", null, null, null, Map.of(), Map.of()))
                .modelSelection(new ModelSelection("OpenAI", "gpt-4.1"))
                .providerName("OpenAI")
                .options(LlmExecutionOptions.builder().streamOutput(true).build())
                .sanitizedMessages(List.of())
                .build();
    }

    private ProviderTaskFallbackService fallbackService(CapturingFallbackRecorder recorder) {
        ProviderTaskFallbackProperties properties = new ProviderTaskFallbackProperties();
        ProviderTaskFallbackProperties.BackupModel backupModel = new ProviderTaskFallbackProperties.BackupModel();
        backupModel.setProvider("Anthropic");
        backupModel.setModel("claude-selection");
        properties.setUseCases(Map.of(ProviderRuntimeUseCase.CONTEXT_FILE_SELECTION.name(), backupModel));
        return new ProviderTaskFallbackService(properties, new DefaultProviderFailureClassifier(), recorder);
    }

    private static class CapturingFallbackRecorder implements ProviderTaskFallbackRecorder {
        private final List<ProviderTaskFallbackRecordCommand> records = new ArrayList<>();

        @Override
        public void record(ProviderTaskFallbackRecordCommand command) {
            records.add(command);
        }

        private ProviderTaskFallbackRecordCommand last() {
            return records.get(records.size() - 1);
        }
    }
}
