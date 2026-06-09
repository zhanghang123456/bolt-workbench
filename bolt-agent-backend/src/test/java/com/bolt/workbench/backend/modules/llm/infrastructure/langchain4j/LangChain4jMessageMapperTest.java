package com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j;

import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptMessage;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptRole;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ToolChoice;
import dev.langchain4j.model.openai.OpenAiChatRequestParameters;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LangChain4jMessageMapperTest {

    private final LangChain4jMessageMapper mapper = new LangChain4jMessageMapper();

    @Test
    void shouldMapSystemUserAndAssistantMessages() {
        ChatRequest request = mapper.toRequest(
                new LlmPrompt("system",
                        List.of(
                                LlmPromptMessage.text(LlmPromptRole.USER, "hello"),
                                LlmPromptMessage.text(LlmPromptRole.ASSISTANT, "draft"))),
                LlmExecutionOptions.builder()
                        .temperature(0.6)
                        .toolChoiceNone(true)
                        .maxTokens(256)
                        .reasoningModel(false)
                        .build(),
                new ModelSelection("OpenAI", "gpt-4o"));

        assertEquals(3, request.messages().size());
        assertInstanceOf(SystemMessage.class, request.messages().get(0));
        assertInstanceOf(UserMessage.class, request.messages().get(1));
        assertInstanceOf(AiMessage.class, request.messages().get(2));
        assertEquals("system", ((SystemMessage) request.messages().get(0)).text());
        assertEquals("hello", ((UserMessage) request.messages().get(1)).singleText());
        assertEquals("draft", ((AiMessage) request.messages().get(2)).text());
        assertSame(ToolChoice.NONE, request.toolChoice());
        assertEquals(0.6, request.temperature());
        assertEquals(256, request.maxOutputTokens());
    }

    @Test
    void shouldUseMaxCompletionTokensForReasoningOpenAiModels() {
        ChatRequest request = mapper.toRequest(
                LlmPrompt.singleUserMessage("system", "question"),
                LlmExecutionOptions.builder()
                        .temperature(1D)
                        .maxCompletionTokens(1024)
                        .toolChoiceNone(true)
                        .reasoningModel(true)
                        .build(),
                new ModelSelection("OpenAI", "gpt-5"));

        assertNull(request.maxOutputTokens());
        assertInstanceOf(OpenAiChatRequestParameters.class, request.parameters());
        assertEquals(1024, ((OpenAiChatRequestParameters) request.parameters()).maxCompletionTokens());
        assertEquals(1D, ((OpenAiChatRequestParameters) request.parameters()).temperature());
        assertSame(ToolChoice.NONE, ((OpenAiChatRequestParameters) request.parameters()).toolChoice());
        assertTrue(((OpenAiChatRequestParameters) request.parameters()).customParameters().isEmpty());
    }

    @Test
    void shouldExcludeReasoningForOpenRouterRequests() {
        ChatRequest request = mapper.toRequest(
                LlmPrompt.singleUserMessage(null, "question"),
                LlmExecutionOptions.builder()
                        .temperature(0D)
                        .maxTokens(512)
                        .toolChoiceNone(true)
                        .reasoningModel(false)
                        .build(),
                new ModelSelection("OpenRouter", "minimax/minimax-m2.5:free"));

        assertInstanceOf(OpenAiChatRequestParameters.class, request.parameters());
        OpenAiChatRequestParameters parameters = (OpenAiChatRequestParameters) request.parameters();
        assertEquals(512, parameters.maxOutputTokens());
        assertEquals(0D, parameters.temperature());
        assertSame(ToolChoice.NONE, parameters.toolChoice());
        assertEquals(Map.of("exclude", true), parameters.customParameters().get("reasoning"));
    }

    @Test
    void shouldExcludeReasoningForOpenRouterReasoningPath() {
        ChatRequest request = mapper.toRequest(
                LlmPrompt.singleUserMessage("system", "question"),
                LlmExecutionOptions.builder()
                        .temperature(1D)
                        .maxCompletionTokens(1024)
                        .reasoningModel(true)
                        .build(),
                new ModelSelection("OpenRouter", "openai/gpt-5"));

        assertInstanceOf(OpenAiChatRequestParameters.class, request.parameters());
        OpenAiChatRequestParameters parameters = (OpenAiChatRequestParameters) request.parameters();
        assertEquals(1024, parameters.maxCompletionTokens());
        assertEquals(Map.of("exclude", true), parameters.customParameters().get("reasoning"));
    }

    @Test
    void shouldKeepNonReasoningRequestsOnCommonMaxOutputTokens() {
        ChatRequest request = mapper.toRequest(
                LlmPrompt.singleUserMessage(null, "question"),
                LlmExecutionOptions.builder()
                        .temperature(0D)
                        .maxTokens(512)
                        .toolChoiceNone(false)
                        .reasoningModel(false)
                        .build(),
                new ModelSelection("Anthropic", "claude-3-5-sonnet"));

        assertEquals(512, request.maxOutputTokens());
        assertNull(request.toolChoice());
        assertEquals(0D, request.temperature());
        assertEquals(512, request.parameters().maxOutputTokens());
    }
    @Test
    void shouldKeepToolSpecificationsOnReasoningOpenAiPath() {
        // T07 子阶段 C / Block A：reasoning + native tool 同开时，toolSpecifications 不得丢失。
        ToolSpecification first = ToolSpecification.builder().name("project_write_file").description("write").build();
        ToolSpecification second = ToolSpecification.builder().name("project_run_command").description("run").build();

        ChatRequest request = mapper.toRequest(
                LlmPrompt.singleUserMessage("system", "question"),
                LlmExecutionOptions.builder()
                        .temperature(1D)
                        .maxCompletionTokens(1024)
                        .toolChoiceNone(true)
                        .reasoningModel(true)
                        .toolSpecifications(List.of(first, second))
                        .build(),
                new ModelSelection("OpenAI", "gpt-5"));

        assertInstanceOf(OpenAiChatRequestParameters.class, request.parameters());
        assertEquals(2, request.toolSpecifications().size());
        assertEquals("project_write_file", request.toolSpecifications().get(0).name());
        assertEquals("project_run_command", request.toolSpecifications().get(1).name());
        assertEquals(2, request.parameters().toolSpecifications().size());
        assertNull(((OpenAiChatRequestParameters) request.parameters()).toolChoice());
    }


    @Test
    void shouldPutDeepseekNativeToolsIntoOpenAiCompatibleParameters() {
        ToolSpecification writeFile = ToolSpecification.builder().name("project_write_file").description("write").build();
        ToolSpecification runCommand = ToolSpecification.builder().name("project_run_command").description("run").build();

        ChatRequest request = mapper.toRequest(
                LlmPrompt.singleUserMessage("system", "question"),
                LlmExecutionOptions.builder()
                        .temperature(0D)
                        .maxTokens(2048)
                        .toolChoiceNone(true)
                        .reasoningModel(false)
                        .toolSpecifications(List.of(writeFile, runCommand))
                        .build(),
                new ModelSelection("Deepseek", "deepseek-v4-flash"));

        assertInstanceOf(OpenAiChatRequestParameters.class, request.parameters());
        OpenAiChatRequestParameters parameters = (OpenAiChatRequestParameters) request.parameters();
        assertEquals(2048, parameters.maxOutputTokens());
        assertEquals(0D, parameters.temperature());
        assertEquals(2, parameters.toolSpecifications().size());
        assertEquals("project_write_file", parameters.toolSpecifications().get(0).name());
        assertEquals("project_run_command", parameters.toolSpecifications().get(1).name());
        assertEquals(2, request.toolSpecifications().size());
        assertNull(parameters.toolChoice());
    }

    @Test
    void shouldThrowBeforeLangChain4jWhenMessageContentIsBlank() {
        LlmPrompt prompt = new LlmPrompt(null, List.of(LlmPromptMessage.text(LlmPromptRole.USER, " ")));

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> mapper.toRequest(prompt, null, new ModelSelection("OpenAI", "gpt-4o")));

        assertEquals("LLM prompt message content must not be empty", exception.getMessage());
    }

}
