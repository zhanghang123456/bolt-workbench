package com.bolt.workbench.backend.modules.context.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.modules.context.contract.parser.LegacyContextAnnotationParser;
import com.bolt.workbench.backend.modules.context.domain.ContextMessage;
import com.bolt.workbench.backend.modules.context.domain.ContextMessageRole;
import com.bolt.workbench.backend.modules.context.infrastructure.llm.ContextPromptTemplateIds;
import com.bolt.workbench.backend.modules.context.infrastructure.llm.LlmChatSummaryGenerator;
import com.bolt.workbench.backend.modules.llm.application.PromptTemplateApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

class ChatSummaryApplicationServiceTest {

    private final PromptTemplateApplicationService promptTemplateApplicationService =
            Mockito.mock(PromptTemplateApplicationService.class);
    private final LlmChatSummaryGenerator llmChatSummaryGenerator = Mockito.mock(LlmChatSummaryGenerator.class);
    private final ChatSummaryApplicationService service = new ChatSummaryApplicationService(
            new LegacyContextAnnotationParser(new ObjectMapper()),
            promptTemplateApplicationService,
            llmChatSummaryGenerator);

    @Test
    void shouldUseAllMessagesWhenNoPreviousSummaryExists() {
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.CHAT_SUMMARY))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.CHAT_SUMMARY, PromptTemplateType.SYSTEM, "summary-system", "in-memory-current"));
        when(llmChatSummaryGenerator.generate(any(), eq("summary-system"), any()))
                .thenReturn(ChatSummaryResult.builder().summary("summary").usage(new LlmUsage(1, 2, 3)).build());

        ChatSummaryCommand command = ChatSummaryCommand.builder()
                .sanitizedMessages(List.of(
                        message("u-1", ContextMessageRole.USER, "first user"),
                        message("a-1", ContextMessageRole.ASSISTANT, "first assistant")))
                .build();

        ChatSummaryResult result = service.generate(command);

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(llmChatSummaryGenerator).generate(eq(command), eq("summary-system"), promptCaptor.capture());
        assertThat(promptCaptor.getValue()).contains("[user] first user");
        assertThat(promptCaptor.getValue()).contains("[assistant] first assistant");
        assertThat(result.getSummary()).isEqualTo("summary");
        assertThat(result.getUsage().getTotalTokens()).isEqualTo(3);
        assertThat(result.getPromptTemplateVersion()).isEqualTo("in-memory-current");
    }

    @Test
    void shouldUseMessagesAfterPreviousSummaryChatId() {
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.CHAT_SUMMARY))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.CHAT_SUMMARY, PromptTemplateType.SYSTEM, "summary-system", "in-memory-current"));
        when(llmChatSummaryGenerator.generate(any(), eq("summary-system"), any()))
                .thenReturn(ChatSummaryResult.builder().summary("summary").build());

        ChatSummaryCommand command = ChatSummaryCommand.builder()
                .sanitizedMessages(List.of(
                        message("u-1", ContextMessageRole.USER, "before summary"),
                        new ContextMessage(
                                "a-1",
                                ContextMessageRole.ASSISTANT,
                                "assistant with summary",
                                List.of(Map.of("type", "chatSummary", "summary", "old summary", "chatId", "u-1"))),
                        message("u-2", ContextMessageRole.USER, "after summary")))
                .build();

        service.generate(command);

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(llmChatSummaryGenerator).generate(eq(command), eq("summary-system"), promptCaptor.capture());
        assertThat(promptCaptor.getValue()).contains("<old_summary>");
        assertThat(promptCaptor.getValue()).contains("old summary");
        assertThat(promptCaptor.getValue()).doesNotContain("[user] before summary");
        assertThat(promptCaptor.getValue()).contains("[assistant] assistant with summary");
        assertThat(promptCaptor.getValue()).contains("[user] after summary");
    }

    @Test
    void shouldFallbackToLegacySliceFromSecondMessageWhenChatIdMissing() {
        when(promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.CHAT_SUMMARY))
                .thenReturn(new PromptTemplate(ContextPromptTemplateIds.CHAT_SUMMARY, PromptTemplateType.SYSTEM, "summary-system", "in-memory-current"));
        when(llmChatSummaryGenerator.generate(any(), eq("summary-system"), any()))
                .thenReturn(ChatSummaryResult.builder().summary("summary").build());

        ChatSummaryCommand command = ChatSummaryCommand.builder()
                .sanitizedMessages(List.of(
                        message("u-1", ContextMessageRole.USER, "first message"),
                        new ContextMessage(
                                "a-1",
                                ContextMessageRole.ASSISTANT,
                                "assistant with summary",
                                List.of(Map.of("type", "chatSummary", "summary", "old summary", "chatId", "missing-id"))),
                        message("u-2", ContextMessageRole.USER, "second message")))
                .build();

        service.generate(command);

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(llmChatSummaryGenerator).generate(eq(command), eq("summary-system"), promptCaptor.capture());
        assertThat(promptCaptor.getValue()).doesNotContain("[user] first message");
        assertThat(promptCaptor.getValue()).contains("[assistant] assistant with summary");
        assertThat(promptCaptor.getValue()).contains("[user] second message");
    }

    private ContextMessage message(String id, ContextMessageRole role, String content) {
        return new ContextMessage(id, role, content, List.of());
    }
}
