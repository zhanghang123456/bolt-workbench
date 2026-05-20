package com.bolt.workbench.backend.modules.chat.application.prompt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.flag.FeatureFlagService;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.llm.application.prompt.LowRiskPromptAdapter;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptProperties;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderContext;
import com.bolt.workbench.backend.modules.llm.domain.PromptResolutionSource;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptTemplates;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ChatMainPromptAdapterTest {

    private final PromptProperties promptProperties = new PromptProperties();
    private final LowRiskPromptAdapter promptAdapter = mock(LowRiskPromptAdapter.class);
    private final FeatureFlagService featureFlagService = mock(FeatureFlagService.class);
    private final ChatMainPromptAdapter adapter = new ChatMainPromptAdapter(
            promptProperties,
            promptAdapter,
            featureFlagService,
            null,
            mock(ProjectActionValidator.class));

    @Test
    void shouldResolveMissingPromptIdToDefaultBackendTemplate() {
        when(promptAdapter.render(eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID), eq(PromptTemplateType.CHAT_SYSTEM),
                any(PromptRenderContext.class), anyMap(), any()))
                .thenReturn(new LowRiskPromptAdapter.RenderedPrompt("rendered-main", PromptResolutionSource.DATABASE, "hash"));

        String rendered = adapter.renderSystemPrompt(command(null), state(), "legacy", "ctx", 99L);

        assertThat(rendered).isEqualTo("rendered-main");
        ArgumentCaptor<Map<String, Object>> variables = ArgumentCaptor.forClass(Map.class);
        verify(promptAdapter).render(eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID), eq(PromptTemplateType.CHAT_SYSTEM),
                any(PromptRenderContext.class), variables.capture(), any());
        assertThat(variables.getValue()).containsEntry("system", "legacy")
                .containsEntry("contextBuffer", "ctx")
                .containsEntry("provider", "OpenRouter")
                .containsEntry("model", "z-ai/glm-4.5-air:free");
    }

    @Test
    void shouldMapFrontendPromptProfilesToBackendTemplates() {
        when(promptAdapter.render(any(PromptTemplateId.class), eq(PromptTemplateType.CHAT_SYSTEM),
                any(PromptRenderContext.class), anyMap(), any()))
                .thenReturn(new LowRiskPromptAdapter.RenderedPrompt("profile", PromptResolutionSource.DATABASE, "hash"));

        adapter.renderSystemPrompt(command("original"), state(), "", "", null);
        adapter.renderSystemPrompt(command("optimized"), state(), "", "", null);

        verify(promptAdapter).render(eq(PromptTemplates.CHAT_MAIN_SYSTEM_ORIGINAL_ID), eq(PromptTemplateType.CHAT_SYSTEM),
                any(PromptRenderContext.class), anyMap(), any());
        verify(promptAdapter).render(eq(PromptTemplates.CHAT_MAIN_SYSTEM_OPTIMIZED_ID), eq(PromptTemplateType.CHAT_SYSTEM),
                any(PromptRenderContext.class), anyMap(), any());
    }

    @Test
    void shouldUseServerFallbackContentFromPromptAdapter() {
        when(promptAdapter.render(eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID), eq(PromptTemplateType.CHAT_SYSTEM),
                any(PromptRenderContext.class), anyMap(), any()))
                .thenReturn(new LowRiskPromptAdapter.RenderedPrompt("server-fallback", PromptResolutionSource.SERVER_FALLBACK, null));

        String rendered = adapter.renderSystemPrompt(command("default"), state(), "", "", null);

        assertThat(rendered).isEqualTo("server-fallback");
    }

    @Test
    void shouldAppendProjectActionFragmentThroughPromptRegistry() {
        when(featureFlagService.useProjectActionEvents()).thenReturn(true);
        when(featureFlagService.useProjectActionLegacyNormalize()).thenReturn(true);
        when(promptAdapter.render(any(PromptTemplateId.class), eq(PromptTemplateType.CHAT_SYSTEM),
                any(PromptRenderContext.class), anyMap(), any()))
                .thenAnswer(invocation -> {
                    PromptTemplateId id = invocation.getArgument(0);
                    String content = id.equals(PromptTemplates.PROJECT_ACTION_V1_FRAGMENT_ID) ? "-project-action" : "main";
                    return new LowRiskPromptAdapter.RenderedPrompt(content, PromptResolutionSource.DATABASE, "hash");
                });

        String rendered = adapter.renderSystemPrompt(command("default"), state(), "", "", null);

        assertThat(rendered).isEqualTo("main-project-action");
        verify(promptAdapter).render(eq(PromptTemplates.PROJECT_ACTION_V1_FRAGMENT_ID), eq(PromptTemplateType.CHAT_SYSTEM),
                any(PromptRenderContext.class), anyMap(), any());
    }

    private ChatExecutionCommand command(String promptId) {
        return ChatExecutionCommand.builder()
                .requestContext(new RequestContext("trace", "request", "client", "workspace", "conversation", Map.of(), Map.of()))
                .providerName("OpenRouter")
                .modelSelection(new ModelSelection("OpenRouter", "z-ai/glm-4.5-air:free"))
                .promptId(promptId)
                .build();
    }

    private ChatExecutionState state() {
        return ChatExecutionState.builder().build();
    }
}
