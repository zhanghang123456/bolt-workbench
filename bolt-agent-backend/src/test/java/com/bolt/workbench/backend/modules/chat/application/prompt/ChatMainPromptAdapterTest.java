package com.bolt.workbench.backend.modules.chat.application.prompt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.common.flag.FeatureFlagService;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode;
import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectActionValidationResult;
import com.bolt.workbench.backend.modules.chat.domain.runid.ChatRunId;
import com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.LegacyBoltArtifactParser;
import com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.ParsedBoltAction;
import com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.ParsedBoltArtifact;
import com.bolt.workbench.backend.modules.llm.application.prompt.LowRiskPromptAdapter;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptProperties;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderContext;
import com.bolt.workbench.backend.modules.llm.domain.PromptResolutionSource;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptTemplates;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ChatMainPromptAdapterTest {

    private final LowRiskPromptAdapter lowRiskPromptAdapter = mock(LowRiskPromptAdapter.class);
    private final PromptProperties promptProperties = new PromptProperties();
    /**
     * 默认所有 ProjectAction flag 返 false，保证所有旧 用例与灰度关闭时字节级一致。
     */
    private final FeatureFlagService featureFlagService = mock(FeatureFlagService.class);
    /**
     * Parser 与 Validator 默认返回 mock、不被调用；Repair 闸门关闭时应保证未产生任何交互。
     */
    private final LegacyBoltArtifactParser legacyBoltArtifactParser = mock(LegacyBoltArtifactParser.class);
    private final ProjectActionValidator projectActionValidator = mock(ProjectActionValidator.class);
    private final ChatMainPromptAdapter adapter =
            new ChatMainPromptAdapter(
                    promptProperties,
                    lowRiskPromptAdapter,
                    featureFlagService,
                    legacyBoltArtifactParser,
                    projectActionValidator);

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

    /**
     * 首轮 build 请求可能没有 legacy system/contextBuffer；进入版本化链路时必须传空串，
     * 让后端默认 chat.main.system 能正常渲染，而不是因必填变量 null 回退。
     */
    @Test
    void shouldUseEmptyVariablesWhenLegacySystemAndContextAreMissing() {
        promptProperties.getChatMain().setSource(PromptProperties.ChatMainSource.COMPOSITE);
        when(lowRiskPromptAdapter.render(
                        eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID),
                        eq(PromptTemplateType.CHAT_SYSTEM),
                        any(PromptRenderContext.class),
                        anyMap(),
                        any()))
                .thenReturn(new LowRiskPromptAdapter.RenderedPrompt("rendered", PromptResolutionSource.IN_MEMORY_FALLBACK, null));

        String rendered = adapter.renderSystemPrompt(command(), executionState(987L), null, null, null);

        assertThat(rendered).isEqualTo("rendered");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> variablesCaptor = ArgumentCaptor.forClass(Map.class);
        verify(lowRiskPromptAdapter).render(
                eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID),
                eq(PromptTemplateType.CHAT_SYSTEM),
                any(PromptRenderContext.class),
                variablesCaptor.capture(),
                any());
        assertThat(variablesCaptor.getValue())
                .containsEntry("system", "")
                .containsEntry("contextBuffer", "")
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

    /**
     * IN_MEMORY 即使误开 fragment 子 flag，也必须保持 legacy 字节级输出，不进入后端片段追加。
     */
    @Test
    void shouldNotAppendCompositeFragmentsWhenSourceIsInMemory() {
        promptProperties.getChatMain().setSource(PromptProperties.ChatMainSource.IN_MEMORY);
        promptProperties.getChatMain().getScaffoldPolicy().setEnabled(true);

        String rendered = adapter.renderSystemPrompt(command(), executionState(123L), "legacy", "buffer", 456L);

        assertThat(rendered).isEqualTo("legacy");
        verifyNoInteractions(lowRiskPromptAdapter);
    }

    /**
     * COMPOSITE + 单 scaffold flag 时追加最小脚手架片段，作为首轮灰度入口。
     */
    @Test
    void shouldAppendScaffoldPolicyWhenSourceCompositeAndFlagEnabled() {
        promptProperties.getChatMain().setSource(PromptProperties.ChatMainSource.COMPOSITE);
        promptProperties.getChatMain().getScaffoldPolicy().setEnabled(true);
        when(lowRiskPromptAdapter.render(
                        eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID),
                        eq(PromptTemplateType.CHAT_SYSTEM),
                        any(PromptRenderContext.class),
                        anyMap(),
                        any()))
                .thenReturn(new LowRiskPromptAdapter.RenderedPrompt("rendered", PromptResolutionSource.DATABASE, "hash"));

        String rendered = adapter.renderSystemPrompt(command(), executionState(123L), "legacy", "buffer", 456L);

        assertThat(rendered).startsWith("rendered");
        assertThat(rendered).contains("NEVER use `npx create-react-app`");
        assertThat(rendered).doesNotContain("<system_constraints>");
        assertThat(rendered).doesNotContain("<database_instructions>");
    }

    /**
     * 三个 COMPOSITE fragment 全开时，顺序必须固定为 runtime -> database -> scaffold。
     */
    @Test
    void shouldAppendCompositeFragmentsInConfiguredOrder() {
        promptProperties.getChatMain().setSource(PromptProperties.ChatMainSource.COMPOSITE);
        promptProperties.getChatMain().getRuntimeConstraints().setEnabled(true);
        promptProperties.getChatMain().getDatabaseInstructions().setEnabled(true);
        promptProperties.getChatMain().getScaffoldPolicy().setEnabled(true);
        when(lowRiskPromptAdapter.render(
                        eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID),
                        eq(PromptTemplateType.CHAT_SYSTEM),
                        any(PromptRenderContext.class),
                        anyMap(),
                        any()))
                .thenReturn(new LowRiskPromptAdapter.RenderedPrompt("rendered", PromptResolutionSource.DATABASE, "hash"));

        String rendered = adapter.renderSystemPrompt(command(), executionState(123L), "legacy", "buffer", 456L);

        assertThat(rendered.indexOf("<system_constraints>"))
                .isLessThan(rendered.indexOf("<database_instructions>"));
        assertThat(rendered.indexOf("<database_instructions>"))
                .isLessThan(rendered.lastIndexOf("NEVER use `npx create-react-app`"));
    }

    /**
     * DATABASE_PRIMARY 不开放 T04 fragment 灰度；即使 flag 为 true，也只保留现有主 prompt 渲染结果。
     */
    @Test
    void shouldNotAppendCompositeFragmentsWhenSourceIsDatabasePrimary() {
        promptProperties.getChatMain().setSource(PromptProperties.ChatMainSource.DATABASE_PRIMARY);
        promptProperties.getChatMain().getScaffoldPolicy().setEnabled(true);
        when(lowRiskPromptAdapter.render(
                        eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID),
                        eq(PromptTemplateType.CHAT_SYSTEM),
                        any(PromptRenderContext.class),
                        anyMap(),
                        any()))
                .thenReturn(new LowRiskPromptAdapter.RenderedPrompt("rendered", PromptResolutionSource.DATABASE, "hash"));

        String rendered = adapter.renderSystemPrompt(command(), executionState(123L), "legacy", "buffer", 456L);

        assertThat(rendered).isEqualTo("rendered");
    }

    /**
     * Fragment 读取异常只回退到 base prompt，不向外抛出，确保 Chat stream 不被灰度片段打断。
     */
    @Test
    void shouldFallbackToBasePromptWhenCompositeFragmentThrows() {
        promptProperties.getChatMain().setSource(PromptProperties.ChatMainSource.COMPOSITE);
        promptProperties.getChatMain().getRuntimeConstraints().setEnabled(true);
        when(lowRiskPromptAdapter.render(
                        eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID),
                        eq(PromptTemplateType.CHAT_SYSTEM),
                        any(PromptRenderContext.class),
                        anyMap(),
                        any()))
                .thenReturn(new LowRiskPromptAdapter.RenderedPrompt("rendered", PromptResolutionSource.DATABASE, "hash"));
        ChatMainPromptAdapter throwingAdapter = new ChatMainPromptAdapter(
                promptProperties,
                lowRiskPromptAdapter,
                featureFlagService,
                legacyBoltArtifactParser,
                projectActionValidator) {
            @Override
            protected String runtimeConstraintsFragment() {
                throw new IllegalStateException("fragment down");
            }
        };

        String rendered = throwingAdapter.renderSystemPrompt(command(), executionState(123L), "legacy", "buffer", 456L);

        assertThat(rendered).isEqualTo("rendered");
    }

    /**
     * basePrompt 为空时，COMPOSITE fragment 仍要独立追加；这是首轮无 legacy system 的关键回归。
     */
    @Test
    void shouldAppendRuntimeConstraintsWhenRenderedBasePromptIsNull() {
        promptProperties.getChatMain().setSource(PromptProperties.ChatMainSource.COMPOSITE);
        promptProperties.getChatMain().getRuntimeConstraints().setEnabled(true);
        when(lowRiskPromptAdapter.render(
                        eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID),
                        eq(PromptTemplateType.CHAT_SYSTEM),
                        any(PromptRenderContext.class),
                        anyMap(),
                        any()))
                .thenReturn(new LowRiskPromptAdapter.RenderedPrompt(null, PromptResolutionSource.IN_MEMORY_FALLBACK, null));

        String rendered = adapter.renderSystemPrompt(command(), executionState(123L), null, null, 456L);

        assertThat(rendered).startsWith("\n\n<system_constraints>");
        assertThat(rendered).contains("CRITICAL: You MUST always follow the <boltArtifact> format.");
    }

    /**
     * 双 flag 默认关闭时 IN_MEMORY 路径输出必须与 legacy 字节级一致，不引入 ProjectAction v1 增量段。
     */
    @Test
    void shouldReturnLegacyByteIdenticalWhenProjectActionFlagsDisabled() {
        promptProperties.getChatMain().setSource(PromptProperties.ChatMainSource.IN_MEMORY);

        String rendered = adapter.renderSystemPrompt(command(), executionState(123L), "legacy", "buffer", 456L);

        assertThat(rendered).isEqualTo("legacy");
        verifyNoInteractions(lowRiskPromptAdapter);
    }

    /**
     * 双 flag 全开 + chatMode=build 下，输出必须以 legacy 为前缀保字节，并在末尾追加含稳定标识的 ProjectAction v1 增量段。
     */
    @Test
    void shouldAppendProjectActionV1FragmentWhenBothFlagsEnabledAndChatModeIsBuild() {
        promptProperties.getChatMain().setSource(PromptProperties.ChatMainSource.IN_MEMORY);
        when(featureFlagService.useProjectActionEvents()).thenReturn(true);
        when(featureFlagService.useProjectActionLegacyNormalize()).thenReturn(true);

        String rendered = adapter.renderSystemPrompt(command(), executionState(123L), "legacy", "buffer", 456L);

        assertThat(rendered).startsWith("legacy");
        assertThat(rendered).contains("ProjectAction v1");
        assertThat(rendered.length()).isGreaterThan("legacy".length());
        verifyNoInteractions(lowRiskPromptAdapter);
    }

    /**
     * Repair flag 开 + chatMode=build + 上下文存在路径不合法的 legacy file action→ 末尾追加含“Repair”标识的片段。
     * 不依赖主增量双 flag，验证 Repair 闸门独立生效。
     */
    @Test
    void shouldAppendProjectActionRepairFragmentWhenRepairFlagOnAndLegacyArtifactHasInvalidFilePath() {
        promptProperties.getChatMain().setSource(PromptProperties.ChatMainSource.IN_MEMORY);
        when(featureFlagService.useProjectActionRepair()).thenReturn(true);
        ParsedBoltAction action = ParsedBoltAction.builder()
                .type("file")
                .attributes(Map.of("filepath", "../etc/passwd"))
                .content("x")
                .complete(true)
                .build();
        ParsedBoltArtifact artifact = ParsedBoltArtifact.builder()
                .artifactId("a-1")
                .title("t")
                .actions(List.of(action))
                .complete(true)
                .build();
        when(legacyBoltArtifactParser.parse("buffer")).thenReturn(List.of(artifact));
        when(projectActionValidator.validateFilePath("../etc/passwd"))
                .thenReturn(ProjectActionValidationResult.rejected("PATH_TRAVERSAL", "unsafe"));

        String rendered = adapter.renderSystemPrompt(command(), executionState(123L), "legacy", "buffer", 456L);

        assertThat(rendered).startsWith("legacy");
        assertThat(rendered).contains("Repair");
        assertThat(rendered.length()).isGreaterThan("legacy".length());
        verifyNoInteractions(lowRiskPromptAdapter);
    }

    /**
     * Repair flag 关 → 即使上下文存在需修复 artifact 也不追加 Repair 段；parser/validator 不应被调用。
     */
    @Test
    void shouldNotAppendProjectActionRepairFragmentWhenRepairFlagDisabled() {
        promptProperties.getChatMain().setSource(PromptProperties.ChatMainSource.IN_MEMORY);
        // Repair flag 默认 false，parser/validator 均为 mock 且未存档。

        String rendered = adapter.renderSystemPrompt(command(), executionState(123L), "legacy", "buffer", 456L);

        assertThat(rendered).isEqualTo("legacy");
        assertThat(rendered).doesNotContain("Repair");
        verifyNoInteractions(lowRiskPromptAdapter);
        verifyNoInteractions(legacyBoltArtifactParser);
        verifyNoInteractions(projectActionValidator);
    }

    /**
     * Repair flag 开但上下文未检出需修复项（解析返回空）→ 不追加 Repair 段；表明“触发检测”亦为独立闸门。
     */
    @Test
    void shouldNotAppendProjectActionRepairFragmentWhenContextHasNoRepairableArtifact() {
        promptProperties.getChatMain().setSource(PromptProperties.ChatMainSource.IN_MEMORY);
        when(featureFlagService.useProjectActionRepair()).thenReturn(true);
        when(legacyBoltArtifactParser.parse("buffer")).thenReturn(List.of());

        String rendered = adapter.renderSystemPrompt(command(), executionState(123L), "legacy", "buffer", 456L);

        assertThat(rendered).isEqualTo("legacy");
        assertThat(rendered).doesNotContain("Repair");
        verifyNoInteractions(lowRiskPromptAdapter);
        verifyNoInteractions(projectActionValidator);
    }

    /**
     * T06 第三阶段组合断言（Happy）：COMPOSITE 渲染源 × 双 flag 全开 × Repair flag 关 × chatMode=build。
     * 期望：basePrompt 经 LowRiskPromptAdapter 渲染为 "rendered"，末尾追加 ProjectAction v1 增量段；Repair 段未追加；
     * 验证从 PromptTemplates 版本化链路读出的增量段与原内联常量字节级一致（通过稳定标识 "ProjectAction v1" 锚定）。
     */
    @Test
    void shouldAppendProjectActionV1FragmentToRenderedPromptWhenSourceCompositeAndDualFlagsEnabled() {
        promptProperties.getChatMain().setSource(PromptProperties.ChatMainSource.COMPOSITE);
        when(featureFlagService.useProjectActionEvents()).thenReturn(true);
        when(featureFlagService.useProjectActionLegacyNormalize()).thenReturn(true);
        when(lowRiskPromptAdapter.render(
                        eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID),
                        eq(PromptTemplateType.CHAT_SYSTEM),
                        any(PromptRenderContext.class),
                        anyMap(),
                        any()))
                .thenReturn(new LowRiskPromptAdapter.RenderedPrompt("rendered", PromptResolutionSource.DATABASE, "hash"));

        String rendered = adapter.renderSystemPrompt(command(), executionState(123L), "legacy", "buffer", 456L);

        assertThat(rendered).startsWith("rendered");
        assertThat(rendered).contains("ProjectAction v1");
        assertThat(rendered).doesNotContain("Repair");
        assertThat(rendered.length()).isGreaterThan("rendered".length());
    }

    /**
     * T06 第三阶段组合断言（Combo）：DATABASE_PRIMARY 渲染源 × 双 flag 全开 × Repair flag 全开 × chatMode=build × 上下文存在非法 file action。
     * 期望：basePrompt 渲染为 "rendered"，末尾依次追加 ProjectAction v1 与 Repair 两个版本化片段；二者均经 PromptTemplates 透出。
     */
    @Test
    void shouldAppendBothFragmentsWhenSourceDatabasePrimaryAndAllProjectActionFlagsEnabledWithRepairableContext() {
        promptProperties.getChatMain().setSource(PromptProperties.ChatMainSource.DATABASE_PRIMARY);
        when(featureFlagService.useProjectActionEvents()).thenReturn(true);
        when(featureFlagService.useProjectActionLegacyNormalize()).thenReturn(true);
        when(featureFlagService.useProjectActionRepair()).thenReturn(true);
        when(lowRiskPromptAdapter.render(
                        eq(PromptTemplates.CHAT_MAIN_SYSTEM_ID),
                        eq(PromptTemplateType.CHAT_SYSTEM),
                        any(PromptRenderContext.class),
                        anyMap(),
                        any()))
                .thenReturn(new LowRiskPromptAdapter.RenderedPrompt("rendered", PromptResolutionSource.DATABASE, "hash"));
        ParsedBoltAction action = ParsedBoltAction.builder()
                .type("file")
                .attributes(Map.of("filepath", "../etc/passwd"))
                .content("x")
                .complete(true)
                .build();
        ParsedBoltArtifact artifact = ParsedBoltArtifact.builder()
                .artifactId("a-1")
                .title("t")
                .actions(List.of(action))
                .complete(true)
                .build();
        when(legacyBoltArtifactParser.parse("buffer")).thenReturn(List.of(artifact));
        when(projectActionValidator.validateFilePath("../etc/passwd"))
                .thenReturn(ProjectActionValidationResult.rejected("PATH_TRAVERSAL", "unsafe"));

        String rendered = adapter.renderSystemPrompt(command(), executionState(123L), "legacy", "buffer", 456L);

        assertThat(rendered).startsWith("rendered");
        assertThat(rendered).contains("ProjectAction v1");
        assertThat(rendered).contains("Repair");
        assertThat(rendered.indexOf("ProjectAction v1")).isLessThan(rendered.indexOf("Repair"));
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
