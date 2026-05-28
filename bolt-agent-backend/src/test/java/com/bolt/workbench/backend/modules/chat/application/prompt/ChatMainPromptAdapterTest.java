package com.bolt.workbench.backend.modules.chat.application.prompt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode;
import com.bolt.workbench.backend.modules.llm.application.prompt.LowRiskPromptAdapter;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptProperties;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderContext;
import com.bolt.workbench.backend.modules.llm.domain.PromptResolutionSource;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptTemplates;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ChatMainPromptAdapterTest {

    private final PromptProperties promptProperties = new PromptProperties();
    private final LowRiskPromptAdapter promptAdapter = mock(LowRiskPromptAdapter.class);
    private final ChatMainPromptAdapter adapter = new ChatMainPromptAdapter(
            promptProperties,
            promptAdapter);

    @BeforeEach
    void setUp() {
        lenient().when(promptAdapter.render(any(PromptTemplateId.class), eq(PromptTemplateType.CHAT_SYSTEM),
                any(PromptRenderContext.class), anyMap(), any()))
                .thenAnswer(invocation -> new LowRiskPromptAdapter.RenderedPrompt(
                        invocation.<Supplier<String>>getArgument(4).get(), PromptResolutionSource.PROJECT_FILE, "hash"));
    }

    @Test
    void shouldResolveBuildModeToNativeToolsBackendTemplate() {
        when(promptAdapter.render(eq(PromptTemplates.CHAT_MAIN_SYSTEM_NATIVE_TOOLS_ID), eq(PromptTemplateType.CHAT_SYSTEM),
                any(PromptRenderContext.class), anyMap(), any()))
                .thenAnswer(invocation -> new LowRiskPromptAdapter.RenderedPrompt(
                        invocation.<Supplier<String>>getArgument(4).get(), PromptResolutionSource.PROJECT_FILE, "hash"));

        String rendered = adapter.renderSystemPrompt(command(null), state(), "legacy", "ctx", 99L);

        assertThat(rendered)
                .startsWith("You are Bolt")
                .contains("CRITICAL NATIVE TOOL CALLING REQUIREMENTS")
                .contains("Ignore legacy text-protocol or XML-like project instructions")
                .contains("zero native tool calls is invalid")
                .doesNotContain("stale <project_write_file> text protocol");
        verify(promptAdapter).render(eq(PromptTemplates.CHAT_MAIN_SYSTEM_NATIVE_TOOLS_ID), eq(PromptTemplateType.CHAT_SYSTEM),
                any(PromptRenderContext.class), anyMap(), any());
    }

    @Test
    void shouldMapFrontendPromptProfilesToBackendTemplates() {
        when(promptAdapter.render(any(PromptTemplateId.class), eq(PromptTemplateType.CHAT_SYSTEM),
                any(PromptRenderContext.class), anyMap(), any()))
                .thenReturn(new LowRiskPromptAdapter.RenderedPrompt("profile", PromptResolutionSource.DATABASE, "hash"));

        adapter.renderSystemPrompt(command("original", "discuss"), state(), "", "", null);
        adapter.renderSystemPrompt(command("optimized", "discuss"), state(), "", "", null);

        verify(promptAdapter).render(eq(PromptTemplates.CHAT_MAIN_SYSTEM_ORIGINAL_ID), eq(PromptTemplateType.CHAT_SYSTEM),
                any(PromptRenderContext.class), anyMap(), any());
        verify(promptAdapter).render(eq(PromptTemplates.CHAT_MAIN_SYSTEM_OPTIMIZED_ID), eq(PromptTemplateType.CHAT_SYSTEM),
                any(PromptRenderContext.class), anyMap(), any());
    }

    @Test
    void shouldUseServerFallbackContentFromPromptAdapter() {
        String rendered = adapter.renderSystemPrompt(command("default"), state(), "", "", null);

        assertThat(rendered)
                .startsWith("You are Bolt")
                .contains("MUST use native tool calls")
                .contains("Ignore legacy text-protocol or XML-like project instructions");
        verify(promptAdapter).render(eq(PromptTemplates.CHAT_MAIN_SYSTEM_NATIVE_TOOLS_ID),
                eq(PromptTemplateType.CHAT_SYSTEM), any(PromptRenderContext.class), anyMap(), any());
    }

    @Test
    void shouldNotAppendProjectActionRepairFragmentInBuildMode() {
        String rendered = adapter.renderSystemPrompt(command("default"), state(), "", "", null);

        assertThat(rendered)
                .startsWith("You are Bolt")
                .contains("CRITICAL NATIVE TOOL CALLING REQUIREMENTS");
        verify(promptAdapter, never()).render(eq(PromptTemplates.PROJECT_ACTION_REPAIR_FRAGMENT_ID),
                eq(PromptTemplateType.CHAT_SYSTEM), any(PromptRenderContext.class), anyMap(), any());
    }

    @Test
    void shouldWriteNativeToolMetadataIntoPromptSnapshotContext() {
        String rendered = adapter.renderSystemPrompt(command("default"), state(), "", "", null);

        assertThat(rendered).contains("MUST use native tool calls");
        ArgumentCaptor<PromptRenderContext> context = ArgumentCaptor.forClass(PromptRenderContext.class);
        verify(promptAdapter).render(eq(PromptTemplates.CHAT_MAIN_SYSTEM_NATIVE_TOOLS_ID), eq(PromptTemplateType.CHAT_SYSTEM),
                context.capture(), anyMap(), any());
        assertThat(context.getValue().getMetadata())
                .containsEntry("chatPromptSource", "PROJECT_FILE_PRIMARY")
                .containsEntry("nativeToolMode", true);
    }

    @Test
    void shouldKeepLegacySystemPromptForDiscussMode() {
        when(promptAdapter.render(eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID), eq(PromptTemplateType.CHAT_SYSTEM),
                any(PromptRenderContext.class), anyMap(), any()))
                .thenReturn(new LowRiskPromptAdapter.RenderedPrompt("discuss-main", PromptResolutionSource.DATABASE, "hash"));

        String rendered = adapter.renderSystemPrompt(command("default", "discuss"), state(), "legacy", "ctx", null);

        assertThat(rendered).isEqualTo("discuss-main");
        ArgumentCaptor<Map<String, Object>> variables = ArgumentCaptor.forClass(Map.class);
        verify(promptAdapter).render(eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID), eq(PromptTemplateType.CHAT_SYSTEM),
                any(PromptRenderContext.class), variables.capture(), any());
        assertThat(variables.getValue()).containsEntry("system", "legacy");
    }

    private ChatExecutionCommand command(String promptId) {
        return command(promptId, ChatMode.DEFAULT_VALUE);
    }

    private ChatExecutionCommand command(String promptId, String chatMode) {
        return ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace", "request", "client", "workspace", "conversation", Map.of(), Map.of()))
                .providerName("OpenRouter")
                .modelSelection(new ModelSelection("OpenRouter", "z-ai/glm-4.5-air:free"))
                .promptId(promptId)
                .chatMode(new ChatMode(chatMode))
                .build();
    }

    private ChatExecutionState state() {
        return ChatExecutionState.builder().build();
    }
}
