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
        when(validator.validateMinimalToolDescriptorSet(ProjectActionToolDescriptors.ACTIVE_SET))
                .thenReturn(ProjectActionValidationResult.accepted());
    }

    /**
     * 默认路径启用 native tools，即使 toolCalling 为 UNKNOWN 也不阻断。
     */
    @Test
    void shouldEnableNativeToolsByDefaultWhenCapabilityUnknown() {
        ChatNativeToolSelection selection = resolver.resolve(ModelCapabilityProfile.unknown("OpenAI", "gpt"));

        assertTrue(selection.isNativeEnabled());
        assertEquals("native_tools", selection.getReasonCode());
        assertEquals(ProjectActionToolDescriptors.ACTIVE_SET.size(), selection.getToolDescriptors().size());
        assertEquals("UNKNOWN", selection.getCapabilitySummary().get("toolCalling"));
        assertNotNull(selection.getToolSchemaHash());
    }

    /**
     * 总开关关闭时 native mode disabled。
     */
    @Test
    void shouldDisableWhenProjectActionFlagDisabled() {
        when(featureFlagService.useProjectActionEvents()).thenReturn(false);

        ChatNativeToolSelection selection = resolver.resolve((ModelCapabilityProfile) null);

        assertFalse(selection.isNativeEnabled());
        assertEquals("project_action_disabled", selection.getReasonCode());
    }

    /**
     * native-tools 子开关关闭时 native mode disabled。
     */
    @Test
    void shouldDisableWhenNativeToolsFlagDisabled() {
        when(featureFlagService.useProjectActionNativeTools()).thenReturn(false);

        ChatNativeToolSelection selection = resolver.resolve((ModelCapabilityProfile) null);

        assertFalse(selection.isNativeEnabled());
        assertEquals("native_tools_disabled", selection.getReasonCode());
    }

    /**
     * descriptor 校验失败时禁止下发工具 schema。
     */
    @Test
    void shouldDisableWhenDescriptorInvalid() {
        when(validator.validateMinimalToolDescriptorSet(ProjectActionToolDescriptors.ACTIVE_SET))
                .thenReturn(ProjectActionValidationResult.rejected("TOOL_DESCRIPTOR_INVALID", "bad"));

        ChatNativeToolSelection selection = resolver.resolve((ModelCapabilityProfile) null);

        assertFalse(selection.isNativeEnabled());
        assertEquals("native_tool_descriptor_invalid", selection.getReasonCode());
    }

    /**
     * 显式 provider/model disable override 是能力之外唯一的模型侧关闭入口。
     */
    @Test
    void shouldDisableWhenExplicitOverrideProvided() {
        ChatNativeToolSelection selection = resolver.resolve(null, true);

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

        assertTrue(resolver.resolve(strictSupported).isStrictMode());
        assertFalse(resolver.resolve(strictUnknown).isStrictMode());
    }
}
