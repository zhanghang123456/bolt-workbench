package com.bolt.workbench.backend.modules.chat.application.tool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.common.flag.FeatureFlagService;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectActionValidationResult;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ProjectActionNativeModeResolverTest {

    private FeatureFlagService featureFlagService;
    private ProjectActionValidator validator;
    private ProjectActionNativeModeResolver resolver;

    @BeforeEach
    void setUp() {
        featureFlagService = mock(FeatureFlagService.class);
        validator = mock(ProjectActionValidator.class);
        resolver = new ProjectActionNativeModeResolver(featureFlagService, validator);
        when(featureFlagService.useProjectActionEvents()).thenReturn(true);
        when(featureFlagService.useProjectActionNativeTools()).thenReturn(true);
        when(validator.validateMinimalToolDescriptorSet(ProjectActionToolDescriptors.BASIC_SET))
                .thenReturn(ProjectActionValidationResult.accepted());
    }

    /**
     * build 模式默认启用 native tools，即使 toolCalling 为 UNKNOWN 也不阻断。
     */
    @Test
    void shouldEnableBuildByDefaultWhenCapabilityUnknown() {
        ChatNativeToolSelection selection = resolver.resolve("build", ModelCapabilityProfile.unknown("OpenAI", "gpt"));

        assertTrue(selection.isNativeEnabled());
        assertEquals("native_tools", selection.getReasonCode());
        assertEquals(ProjectActionToolDescriptors.BASIC_SET.size(), selection.getToolDescriptors().size());
        assertEquals("UNKNOWN", selection.getCapabilitySummary().get("toolCalling"));
        assertNotNull(selection.getToolSchemaHash());
    }

    /**
     * discuss 模式禁用项目动作，不产生 native tool descriptors。
     */
    @Test
    void shouldDisableDiscussMode() {
        ChatNativeToolSelection selection = resolver.resolve("discuss", ModelCapabilityProfile.unknown("OpenAI", "gpt"));

        assertFalse(selection.isNativeEnabled());
        assertEquals("chat_mode_discuss", selection.getReasonCode());
    }

    /**
     * 总开关关闭时 native mode disabled。
     */
    @Test
    void shouldDisableWhenProjectActionFlagDisabled() {
        when(featureFlagService.useProjectActionEvents()).thenReturn(false);

        ChatNativeToolSelection selection = resolver.resolve("build", null);

        assertFalse(selection.isNativeEnabled());
        assertEquals("project_action_disabled", selection.getReasonCode());
    }

    /**
     * native-tools 子开关关闭时 native mode disabled。
     */
    @Test
    void shouldDisableWhenNativeToolsFlagDisabled() {
        when(featureFlagService.useProjectActionNativeTools()).thenReturn(false);

        ChatNativeToolSelection selection = resolver.resolve("build", null);

        assertFalse(selection.isNativeEnabled());
        assertEquals("native_tools_disabled", selection.getReasonCode());
    }

    /**
     * descriptor 校验失败时禁止下发工具 schema。
     */
    @Test
    void shouldDisableWhenDescriptorInvalid() {
        when(validator.validateMinimalToolDescriptorSet(ProjectActionToolDescriptors.BASIC_SET))
                .thenReturn(ProjectActionValidationResult.rejected("TOOL_DESCRIPTOR_INVALID", "bad"));

        ChatNativeToolSelection selection = resolver.resolve("build", null);

        assertFalse(selection.isNativeEnabled());
        assertEquals("native_tool_descriptor_invalid", selection.getReasonCode());
    }

    /**
     * 显式 provider/model disable override 是能力之外唯一的模型侧关闭入口。
     */
    @Test
    void shouldDisableWhenExplicitOverrideProvided() {
        ChatNativeToolSelection selection = resolver.resolve("build", null, true);

        assertFalse(selection.isNativeEnabled());
        assertEquals("provider_model_native_disabled", selection.getReasonCode());
    }

    /**
     * strictToolCalling 控制 strictMode；UNKNOWN/UNSUPPORTED 下仍启用普通 schema。
     */
    @Test
    void shouldMapStrictToolCallingToStrictModeOnly() {
        ModelCapabilityProfile strictSupported = ModelCapabilityProfile.unknown("OpenAI", "gpt")
                .toBuilder()
                .strictToolCalling(CapabilitySupport.SUPPORTED)
                .build();
        ModelCapabilityProfile strictUnknown = ModelCapabilityProfile.unknown("OpenAI", "gpt")
                .toBuilder()
                .strictToolCalling(CapabilitySupport.UNKNOWN)
                .build();

        assertTrue(resolver.resolve("build", strictSupported).isStrictMode());
        assertFalse(resolver.resolve("build", strictUnknown).isStrictMode());
    }
}
