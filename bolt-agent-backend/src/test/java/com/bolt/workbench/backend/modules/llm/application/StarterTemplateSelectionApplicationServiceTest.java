package com.bolt.workbench.backend.modules.llm.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

class StarterTemplateSelectionApplicationServiceTest {

    /**
     * AiServices 分类成功时必须返回结构化 template/title，而不是 legacy 顶层 text。
     */
    @Test
    void shouldReturnStructuredSelectionFromAiService() {
        ConfigOnlyModelBridgeFactory bridgeFactory = Mockito.mock(ConfigOnlyModelBridgeFactory.class);
        ChatModel chatModel = Mockito.mock(ChatModel.class);
        LlmCallApplicationService.ResolvedModelBridge bridge = LlmCallApplicationService.ResolvedModelBridge.builder()
                .modelSelection(new ModelSelection("OpenAI", "gpt-4.1"))
                .modelInfo(new ModelInfo("gpt-4.1", "GPT-4.1", "OpenAI", 128000, 16384))
                .chatModel(chatModel)
                .build();
        when(bridgeFactory.create("OpenAI", "gpt-4.1", false, ProviderRuntimeUseCase.LLM_CALL)).thenReturn(bridge);
        when(chatModel.chat(any(ChatRequest.class))).thenReturn(ChatResponse.builder()
                .aiMessage(AiMessage.from("""
                        <selection>
                          <templateName>Vite React</templateName>
                          <title>Todo App</title>
                        </selection>
                        """))
                .build());

        StarterTemplateSelectionApplicationService service = new StarterTemplateSelectionApplicationService(bridgeFactory);

        StarterTemplateSelectionApplicationService.StarterTemplateSelectionResult result = service.select(
                StarterTemplateSelectionCommand.builder()
                        .message("Build a todo app")
                        .model("gpt-4.1")
                        .providerName("OpenAI")
                        .build());

        assertEquals("Vite React", result.template());
        assertEquals("Todo App", result.title());
        verify(bridgeFactory).create("OpenAI", "gpt-4.1", false, ProviderRuntimeUseCase.LLM_CALL);

        ArgumentCaptor<ChatRequest> requestCaptor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chatModel).chat(requestCaptor.capture());
        assertEquals(1, requestCaptor.getValue().messages().size());
    }

    /**
     * 模型返回缺少 templateName 时统一回退 blank，避免前端导入不存在的模板 key。
     */
    @Test
    void shouldFallbackToBlankWhenAiServiceReturnsInvalidSelection() {
        ConfigOnlyModelBridgeFactory bridgeFactory = Mockito.mock(ConfigOnlyModelBridgeFactory.class);
        ChatModel chatModel = Mockito.mock(ChatModel.class);
        when(bridgeFactory.create(eq(null), eq(null), eq(false), eq(ProviderRuntimeUseCase.LLM_CALL)))
                .thenReturn(LlmCallApplicationService.ResolvedModelBridge.builder()
                        .modelSelection(new ModelSelection("OpenAI", "gpt-4.1"))
                        .modelInfo(new ModelInfo("gpt-4.1", "GPT-4.1", "OpenAI", 128000, 16384))
                        .chatModel(chatModel)
                        .build());
        when(chatModel.chat(any(ChatRequest.class))).thenReturn(ChatResponse.builder()
                .aiMessage(AiMessage.from("no xml at all"))
                .build());

        StarterTemplateSelectionApplicationService service = new StarterTemplateSelectionApplicationService(bridgeFactory);

        StarterTemplateSelectionApplicationService.StarterTemplateSelectionResult result = service.select(
                StarterTemplateSelectionCommand.builder().message("Write a script").build());

        assertEquals("blank", result.template());
        assertEquals("", result.title());
    }
}
