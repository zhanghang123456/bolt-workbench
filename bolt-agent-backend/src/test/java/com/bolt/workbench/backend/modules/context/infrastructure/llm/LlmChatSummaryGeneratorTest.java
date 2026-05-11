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
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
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
        when(llmCallApplicationService.execute(any(), org.mockito.ArgumentMatchers.eq(ProviderRuntimeUseCase.CHAT_SUMMARY)))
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
        verify(llmCallApplicationService).execute(commandCaptor.capture(), org.mockito.ArgumentMatchers.eq(ProviderRuntimeUseCase.CHAT_SUMMARY));
        assertThat(commandCaptor.getValue().getPrompt().getSystem()).isEqualTo("summary-system");
        assertThat(commandCaptor.getValue().getPrompt().getMessages()).singleElement()
                .extracting("content")
                .isEqualTo("summary-user");
        assertThat(commandCaptor.getValue().getOptions().streamOutputEnabled()).isFalse();
        assertThat(commandCaptor.getValue().getOptions().getToolChoiceNone()).isTrue();
        assertThat(result.getSummary()).isEqualTo("summary text");
        assertThat(result.getUsage().getTotalTokens()).isEqualTo(9);
    }
}
