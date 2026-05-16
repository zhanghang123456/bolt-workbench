package com.bolt.workbench.backend.modules.chat.application.prompt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode;
import com.bolt.workbench.backend.modules.chat.domain.runid.ChatRunId;
import com.bolt.workbench.backend.modules.llm.application.prompt.LowRiskPromptAdapter;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptProperties;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderContext;
import com.bolt.workbench.backend.modules.llm.domain.PromptResolutionSource;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptTemplates;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ChatMainPromptAdapterTest {

    private final LowRiskPromptAdapter lowRiskPromptAdapter = mock(LowRiskPromptAdapter.class);
    private final PromptProperties promptProperties = new PromptProperties();
    private final ChatMainPromptAdapter adapter = new ChatMainPromptAdapter(promptProperties, lowRiskPromptAdapter);

    @Test
    void shouldReturnLegacyPromptWithoutRenderingWhenSourceIsInMemory() {
        promptProperties.getChatMain().setSource(PromptProperties.ChatMainSource.IN_MEMORY);

        String rendered = adapter.renderSystemPrompt(command(), executionState(123L), "legacy", "buffer", 456L);

        assertThat(rendered).isEqualTo("legacy");
        verifyNoInteractions(lowRiskPromptAdapter);
    }

    @Test
    void shouldRenderChatMainPromptWithRunAndContextSnapshotMetadataWhenSourceIsComposite() {
        promptProperties.getChatMain().setSource(PromptProperties.ChatMainSource.COMPOSITE);
        promptProperties.getResolution().setEnvironment("prod");
        when(lowRiskPromptAdapter.render(
                        eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID),
                        eq(PromptTemplateType.CHAT_SYSTEM),
                        any(PromptRenderContext.class),
                        anyMap(),
                        any()))
                .thenReturn(new LowRiskPromptAdapter.RenderedPrompt("rendered", PromptResolutionSource.DATABASE, "hash"));

        String rendered = adapter.renderSystemPrompt(command(), executionState(987L), "legacy", "buffer", 456L);

        assertThat(rendered).isEqualTo("rendered");
        ArgumentCaptor<PromptRenderContext> contextCaptor = ArgumentCaptor.forClass(PromptRenderContext.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> variablesCaptor = ArgumentCaptor.forClass(Map.class);
        verify(lowRiskPromptAdapter).render(
                eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID),
                eq(PromptTemplateType.CHAT_SYSTEM),
                contextCaptor.capture(),
                variablesCaptor.capture(),
                any());
        PromptRenderContext context = contextCaptor.getValue();
        assertThat(context.getTraceId()).isEqualTo("trace-1");
        assertThat(context.getRunId()).isEqualTo("987");
        assertThat(context.getConversationId()).isEqualTo("conversation-1");
        assertThat(context.getContextSnapshotId()).isEqualTo("456");
        assertThat(context.getProvider()).isEqualTo("openai");
        assertThat(context.getModel()).isEqualTo("gpt-4o");
        assertThat(context.getChatMode()).isEqualTo("build");
        assertThat(context.getEnvironment()).isEqualTo("prod");
        assertThat(context.getMetadata()).containsEntry("chatPromptSource", "COMPOSITE");
        assertThat(variablesCaptor.getValue())
                .containsEntry("system", "legacy")
                .containsEntry("contextBuffer", "buffer")
                .containsEntry("provider", "openai")
                .containsEntry("model", "gpt-4o");
    }

    @Test
    void shouldFallbackToRequestIdWhenRunIdIsUnavailable() {
        promptProperties.getChatMain().setSource(PromptProperties.ChatMainSource.DATABASE_PRIMARY);
        when(lowRiskPromptAdapter.render(
                        eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID),
                        eq(PromptTemplateType.CHAT_SYSTEM),
                        any(PromptRenderContext.class),
                        anyMap(),
                        any()))
                .thenReturn(new LowRiskPromptAdapter.RenderedPrompt("rendered", PromptResolutionSource.IN_MEMORY_FALLBACK, null));

        adapter.renderSystemPrompt(command(), executionState(null), "legacy", "buffer", null);

        ArgumentCaptor<PromptRenderContext> contextCaptor = ArgumentCaptor.forClass(PromptRenderContext.class);
        verify(lowRiskPromptAdapter).render(
                eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID),
                eq(PromptTemplateType.CHAT_SYSTEM),
                contextCaptor.capture(),
                anyMap(),
                any());
        assertThat(contextCaptor.getValue().getRunId()).isEqualTo("request-1");
        assertThat(contextCaptor.getValue().getContextSnapshotId()).isNull();
        assertThat(contextCaptor.getValue().getMetadata()).containsEntry("chatPromptSource", "DATABASE_PRIMARY");
    }

    /**
     * 验证内部调用缺失 chatMode 时，Prompt resolution 仍使用统一默认 build。
     */
    @Test
    void shouldUseDefaultChatModeWhenCommandModeIsMissing() {
        promptProperties.getChatMain().setSource(PromptProperties.ChatMainSource.DATABASE_PRIMARY);
        when(lowRiskPromptAdapter.render(
                        eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID),
                        eq(PromptTemplateType.CHAT_SYSTEM),
                        any(PromptRenderContext.class),
                        anyMap(),
                        any()))
                .thenReturn(new LowRiskPromptAdapter.RenderedPrompt("rendered", PromptResolutionSource.IN_MEMORY_FALLBACK, null));

        adapter.renderSystemPrompt(commandWithoutMode(), executionState(123L), "legacy", "buffer", null);

        ArgumentCaptor<PromptRenderContext> contextCaptor = ArgumentCaptor.forClass(PromptRenderContext.class);
        verify(lowRiskPromptAdapter).render(
                eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID),
                eq(PromptTemplateType.CHAT_SYSTEM),
                contextCaptor.capture(),
                anyMap(),
                any());
        assertThat(contextCaptor.getValue().getChatMode()).isEqualTo(ChatMode.DEFAULT_VALUE);
    }

    @Test
    void shouldFallbackToLegacyPromptWhenRenderingFails() {
        promptProperties.getChatMain().setSource(PromptProperties.ChatMainSource.COMPOSITE);
        when(lowRiskPromptAdapter.render(
                        eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID),
                        eq(PromptTemplateType.CHAT_SYSTEM),
                        any(PromptRenderContext.class),
                        anyMap(),
                        any()))
                .thenThrow(new IllegalStateException("boom"));

        String rendered = adapter.renderSystemPrompt(command(), executionState(123L), "legacy", "buffer", 456L);

        assertThat(rendered).isEqualTo("legacy");
    }

    private ChatExecutionCommand command() {
        return ChatExecutionCommand.builder()
                .requestContext(new RequestContext(
                        "trace-1",
                        "request-1",
                        "client-1",
                        "workspace-1",
                        "conversation-1",
                        Map.of(),
                        Map.of()))
                .providerName("openai")
                .modelSelection(new ModelSelection("openai", "gpt-4o"))
                .chatMode(new ChatMode("build"))
                .build();
    }

    /**
     * 构造缺失 chatMode 的命令，覆盖绕过请求归一化的内部调用路径。
     */
    private ChatExecutionCommand commandWithoutMode() {
        return ChatExecutionCommand.builder()
                .requestContext(new RequestContext(
                        "trace-1",
                        "request-1",
                        "client-1",
                        "workspace-1",
                        "conversation-1",
                        Map.of(),
                        Map.of()))
                .providerName("openai")
                .modelSelection(new ModelSelection("openai", "gpt-4o"))
                .build();
    }

    private ChatExecutionState executionState(Long runId) {
        return ChatExecutionState.builder()
                .runId(runId == null ? null : ChatRunId.fromLong(runId))
                .build();
    }
}
