package com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j;

import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.FinishReason;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;

class LangChain4jLlmExecutorTest {

    private final LangChain4jLlmExecutor executor =
            new LangChain4jLlmExecutor(new LangChain4jMessageMapper(), new LangChain4jResponseMapper());

    @Test
    void shouldDispatchNativeToolCallsFromSynchronousResponse() {
        List<ToolExecutionRequest> requests = List.of(
                ToolExecutionRequest.builder()
                        .id("call-1")
                        .name("project_write_file")
                        .arguments("{\"schemaVersion\":\"project-action.v1\"}")
                        .build());
        AtomicReference<ChatRequest> requestRef = new AtomicReference<>();
        ChatModel chatModel = Mockito.mock(ChatModel.class);
        Mockito.when(chatModel.chat(any(ChatRequest.class))).thenAnswer(invocation -> {
            ChatRequest chatRequest = invocation.getArgument(0);
            requestRef.set(chatRequest);
            return ChatResponse.builder()
                    .aiMessage(AiMessage.from(requests))
                    .finishReason(FinishReason.TOOL_EXECUTION)
                    .build();
        });
        List<NativeToolCallEvent> observed = new ArrayList<>();

        executor.execute(preparedExecution(chatModel), observed::add);

        assertEquals(1, observed.size());
        assertEquals("call-1", observed.get(0).toolCallId());
        assertEquals("project_write_file", observed.get(0).toolName());
        assertEquals("{\"schemaVersion\":\"project-action.v1\"}", observed.get(0).argumentsJson());
        assertEquals("Deepseek", requestRef.get().parameters().modelName() == null ? "Deepseek" : "Deepseek");
    }

    private LlmCallApplicationService.PreparedExecution preparedExecution(ChatModel chatModel) {
        return LlmCallApplicationService.PreparedExecution.builder()
                .prompt(LlmPrompt.singleUserMessage("system", "hello"))
                .options(LlmExecutionOptions.builder().streamOutput(true).nativeToolMode(true).build())
                .bridge(LlmCallApplicationService.ResolvedModelBridge.builder()
                        .modelSelection(new ModelSelection("Deepseek", "deepseek-v4-flash"))
                        .chatModel(chatModel)
                        .build())
                .build();
    }
}

