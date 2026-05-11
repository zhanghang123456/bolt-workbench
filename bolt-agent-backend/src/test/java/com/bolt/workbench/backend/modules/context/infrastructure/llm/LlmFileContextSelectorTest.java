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
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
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
        when(llmCallApplicationService.execute(any(), org.mockito.ArgumentMatchers.eq(ProviderRuntimeUseCase.CONTEXT_SELECTION)))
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
        verify(llmCallApplicationService).execute(commandCaptor.capture(), org.mockito.ArgumentMatchers.eq(ProviderRuntimeUseCase.CONTEXT_SELECTION));
        assertThat(commandCaptor.getValue().getPrompt().getSystem()).isEqualTo("selection-system");
        assertThat(commandCaptor.getValue().getPrompt().getMessages()).singleElement()
                .extracting("content")
                .isEqualTo("selection-user");
        assertThat(commandCaptor.getValue().getOptions().streamOutputEnabled()).isFalse();
        assertThat(commandCaptor.getValue().getOptions().getToolChoiceNone()).isTrue();
    }
}
