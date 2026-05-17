package com.bolt.workbench.backend.modules.context.infrastructure.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.context.application.ChatSummaryCommand;
import com.bolt.workbench.backend.modules.context.application.ChatSummaryResult;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionCommand;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionResult;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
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

class LlmChatSummaryGeneratorTest {

    private final LlmCallApplicationService llmCallApplicationService = Mockito.mock(LlmCallApplicationService.class);
    private final LlmChatSummaryGenerator generator = new LlmChatSummaryGenerator(llmCallApplicationService);

    @Test
    void shouldDelegateSummaryGenerationToNonStreamingLlmExecution() {
        when(llmCallApplicationService.execute(any(), org.mockito.ArgumentMatchers.eq(ProviderRuntimeUseCase.CONTEXT_SUMMARY)))
                .thenReturn(LlmExecutionResult.builder()
                        .text("summary text")
                        .usage(new LlmUsage(4, 5, 9))
                        .build());

        ChatSummaryCommand command = ChatSummaryCommand.builder()
                .requestContext(new RequestContext("trace-1", "req-1", null, null, null, Map.of(), Map.of()))
                .modelSelection(new ModelSelection("OpenAI", "gpt-4.1"))
                .providerName("OpenAI")
                .options(LlmExecutionOptions.builder().temperature(0.2).streamOutput(true).build())
                .requestBodyApiKeys(Map.of("OpenAI", "sk-test"))
                .sanitizedMessages(List.of())
                .build();

        ChatSummaryResult result = generator.generate(command, "summary-system", "summary-user");

        ArgumentCaptor<LlmExecutionCommand> commandCaptor = ArgumentCaptor.forClass(LlmExecutionCommand.class);
        verify(llmCallApplicationService).execute(commandCaptor.capture(), org.mockito.ArgumentMatchers.eq(ProviderRuntimeUseCase.CONTEXT_SUMMARY));
        assertThat(commandCaptor.getValue().getPrompt().getSystem()).isEqualTo("summary-system");
        assertThat(commandCaptor.getValue().getPrompt().getMessages()).singleElement()
                .extracting("content")
                .isEqualTo("summary-user");
        assertThat(commandCaptor.getValue().getOptions().streamOutputEnabled()).isFalse();
        assertThat(commandCaptor.getValue().getOptions().getToolChoiceNone()).isTrue();
        assertThat(result.getSummary()).isEqualTo("summary text");
        assertThat(result.getUsage().getTotalTokens()).isEqualTo(9);
    }

    @Test
    void shouldUseBackupSummaryWhenPrimaryFails() {
        CapturingFallbackRecorder recorder = new CapturingFallbackRecorder();
        LlmChatSummaryGenerator fallbackGenerator = new LlmChatSummaryGenerator(llmCallApplicationService, fallbackService(recorder));
        when(llmCallApplicationService.execute(any(), org.mockito.ArgumentMatchers.eq(ProviderRuntimeUseCase.CONTEXT_SUMMARY)))
                .thenThrow(new IllegalStateException("primary timeout"))
                .thenReturn(LlmExecutionResult.builder()
                        .text("backup summary")
                        .usage(new LlmUsage(2, 3, 5))
                        .build());

        ChatSummaryResult result = fallbackGenerator.generate(command(), "summary-system", "summary-user");

        ArgumentCaptor<LlmExecutionCommand> commandCaptor = ArgumentCaptor.forClass(LlmExecutionCommand.class);
        verify(llmCallApplicationService, Mockito.times(2))
                .execute(commandCaptor.capture(), org.mockito.ArgumentMatchers.eq(ProviderRuntimeUseCase.CONTEXT_SUMMARY));
        assertThat(commandCaptor.getAllValues().get(1).getModelSelection().getProvider()).isEqualTo("Anthropic");
        assertThat(result.getSummary()).isEqualTo("backup summary");
        assertThat(result.isSkipped()).isFalse();
        assertThat(recorder.last().getOutcome()).isEqualTo(ProviderTaskFallbackOutcome.BACKUP_SUCCEEDED);
    }

    @Test
    void shouldMarkSummarySkippedWhenPrimaryAndBackupFail() {
        CapturingFallbackRecorder recorder = new CapturingFallbackRecorder();
        LlmChatSummaryGenerator fallbackGenerator = new LlmChatSummaryGenerator(llmCallApplicationService, fallbackService(recorder));
        when(llmCallApplicationService.execute(any(), org.mockito.ArgumentMatchers.eq(ProviderRuntimeUseCase.CONTEXT_SUMMARY)))
                .thenThrow(new IllegalStateException("primary failed"))
                .thenThrow(new IllegalStateException("backup failed"));

        ChatSummaryResult result = fallbackGenerator.generate(command(), "summary-system", "summary-user");

        assertThat(result.isSkipped()).isTrue();
        assertThat(result.getSummary()).isNull();
        assertThat(recorder.last().getOutcome()).isEqualTo(ProviderTaskFallbackOutcome.SUMMARY_SKIPPED);
    }

    private ChatSummaryCommand command() {
        return ChatSummaryCommand.builder()
                .requestContext(new RequestContext("trace-1", "req-1", null, null, null, Map.of(), Map.of()))
                .modelSelection(new ModelSelection("OpenAI", "gpt-4.1"))
                .providerName("OpenAI")
                .options(LlmExecutionOptions.builder().streamOutput(true).build())
                .requestBodyApiKeys(Map.of("OpenAI", "sk-test"))
                .sanitizedMessages(List.of())
                .build();
    }

    private ProviderTaskFallbackService fallbackService(CapturingFallbackRecorder recorder) {
        ProviderTaskFallbackProperties properties = new ProviderTaskFallbackProperties();
        ProviderTaskFallbackProperties.BackupModel backupModel = new ProviderTaskFallbackProperties.BackupModel();
        backupModel.setProvider("Anthropic");
        backupModel.setModel("claude-summary");
        properties.setUseCases(Map.of(ProviderRuntimeUseCase.CONTEXT_SUMMARY.name(), backupModel));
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
