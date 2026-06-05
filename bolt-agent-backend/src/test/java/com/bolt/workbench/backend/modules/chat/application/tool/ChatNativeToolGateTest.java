package com.bolt.workbench.backend.modules.chat.application.tool;

import com.bolt.workbench.backend.common.flag.FeatureFlagService;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectActionValidationResult;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * ChatNativeToolGate 兼容门面 focused test。
 * gate 只委托 native-only resolver，UNKNOWN 能力不再触发文本协议 fallback。
 */
class ChatNativeToolGateTest {

    /**
     * build 默认 native：总开关与 native-tools 开启时输出 ACTIVE_SET descriptors。
     */
    @Test
    void shouldOpenGateWhenFlagEnabledAndCapabilitySupported() {
        FeatureFlagService featureFlagService = mock(FeatureFlagService.class);
        when(featureFlagService.useProjectActionEvents()).thenReturn(true);
        when(featureFlagService.useProjectActionNativeTools()).thenReturn(true);
        ChatNativeToolGate gate = new ChatNativeToolGate(featureFlagService);

        ModelCapabilityProfile profile = ModelCapabilityProfile.unknown("openai", "gpt-test")
                .toBuilder().toolCalling(CapabilitySupport.SUPPORTED).build();

        ChatNativeToolSelection selection = gate.select(profile);

        assertTrue(selection.isNativeEnabled());
        assertEquals(ProjectActionToolDescriptors.ACTIVE_SET.size(), selection.getToolDescriptors().size());
        assertEquals(
                ProjectActionToolDescriptors.ACTIVE_SET.get(0).getName(),
                selection.getToolDescriptors().get(0).getName());
    }

    /**
     * UNSUPPORTED 能力只作为诊断字段，不阻断 build native 主路径。
     */
    @Test
    void shouldNotFallbackWhenCapabilityUnsupportedBecauseCapabilityIsDiagnosticOnly() {
        FeatureFlagService featureFlagService = mock(FeatureFlagService.class);
        when(featureFlagService.useProjectActionEvents()).thenReturn(true);
        when(featureFlagService.useProjectActionNativeTools()).thenReturn(true);
        ChatNativeToolGate gate = new ChatNativeToolGate(featureFlagService);

        ModelCapabilityProfile profile = ModelCapabilityProfile.unknown("openai", "gpt-test")
                .toBuilder().toolCalling(CapabilitySupport.UNSUPPORTED).build();

        ChatNativeToolSelection selection = gate.select(profile);

        assertTrue(selection.isNativeEnabled());
        assertEquals("UNSUPPORTED", selection.getCapabilitySummary().get("toolCalling"));
    }

    /**
     * UNKNOWN 能力不阻断 native，resolver 会把 UNKNOWN 留在 capabilitySummary 中。
     */
    @Test
    void shouldEnableWhenCapabilityUnknown() {
        FeatureFlagService featureFlagService = mock(FeatureFlagService.class);
        when(featureFlagService.useProjectActionEvents()).thenReturn(true);
        when(featureFlagService.useProjectActionNativeTools()).thenReturn(true);
        ChatNativeToolGate gate = new ChatNativeToolGate(featureFlagService);

        ModelCapabilityProfile profile = ModelCapabilityProfile.unknown("openai", "gpt-test");

        ChatNativeToolSelection selection = gate.select(profile);

        assertTrue(selection.isNativeEnabled());
        assertEquals("UNKNOWN", selection.getCapabilitySummary().get("toolCalling"));
    }

    /**
     * profile 为 null 时按 UNKNOWN 诊断处理，不阻断 build native 默认路径。
     */
    @Test
    void shouldEnableWhenProfileNull() {
        FeatureFlagService featureFlagService = mock(FeatureFlagService.class);
        when(featureFlagService.useProjectActionEvents()).thenReturn(true);
        when(featureFlagService.useProjectActionNativeTools()).thenReturn(true);
        ChatNativeToolGate gate = new ChatNativeToolGate(featureFlagService);

        ChatNativeToolSelection selection = gate.select((ModelCapabilityProfile) null);

        assertTrue(selection.isNativeEnabled());
        assertEquals("UNKNOWN", selection.getCapabilitySummary().get("toolCalling"));
    }

    /**
     * project-action 总开关关闭时必须 disabled。
     */
    @Test
    void shouldFallbackWhenFlagDisabledEvenIfSupported() {
        FeatureFlagService featureFlagService = mock(FeatureFlagService.class);
        when(featureFlagService.useProjectActionEvents()).thenReturn(false);
        when(featureFlagService.useProjectActionNativeTools()).thenReturn(false);
        ChatNativeToolGate gate = new ChatNativeToolGate(featureFlagService);

        ModelCapabilityProfile profile = ModelCapabilityProfile.unknown("openai", "gpt-test")
                .toBuilder().toolCalling(CapabilitySupport.SUPPORTED).build();

        ChatNativeToolSelection selection = gate.select(profile);

        assertFalse(selection.isNativeEnabled());
        assertTrue(selection.getToolDescriptors().isEmpty());
        assertEquals("project_action_disabled", selection.getReasonCode());
    }

    /**
     * CapabilitySupport 重载只影响诊断摘要，不改变 native 默认启用规则。
     */
    @Test
    void shouldDelegateConsistentlyAcrossOverloads() {
        FeatureFlagService featureFlagService = mock(FeatureFlagService.class);
        when(featureFlagService.useProjectActionEvents()).thenReturn(true);
        when(featureFlagService.useProjectActionNativeTools()).thenReturn(true);
        ChatNativeToolGate gate = new ChatNativeToolGate(featureFlagService);

        ChatNativeToolSelection supported = gate.select(CapabilitySupport.SUPPORTED);
        ChatNativeToolSelection unsupported = gate.select(CapabilitySupport.UNSUPPORTED);
        ChatNativeToolSelection unknown = gate.select(CapabilitySupport.UNKNOWN);
        ChatNativeToolSelection nullSupport = gate.select((CapabilitySupport) null);

        assertTrue(supported.isNativeEnabled());
        assertTrue(unsupported.isNativeEnabled());
        assertTrue(unknown.isNativeEnabled());
        assertTrue(nullSupport.isNativeEnabled());
    }

    /**
     * validator 拒绝 ACTIVE_SET 时 native mode 必须 disabled，避免下发不完整 descriptors。
     */
    @Test
    void shouldFallbackWhenValidatorRejectsDescriptors() {
        FeatureFlagService featureFlagService = mock(FeatureFlagService.class);
        when(featureFlagService.useProjectActionEvents()).thenReturn(true);
        when(featureFlagService.useProjectActionNativeTools()).thenReturn(true);
        ProjectActionValidator validator = mock(ProjectActionValidator.class);
        when(validator.validateMinimalToolDescriptorSet(ProjectActionToolDescriptors.ACTIVE_SET))
                .thenReturn(ProjectActionValidationResult.rejected("TOOL_DESCRIPTOR_INVALID", "forced reject"));
        ChatNativeToolGate gate = new ChatNativeToolGate(featureFlagService, validator);

        ModelCapabilityProfile profile = ModelCapabilityProfile.unknown("openai", "gpt-test")
                .toBuilder().toolCalling(CapabilitySupport.SUPPORTED).build();

        ChatNativeToolSelection selection = gate.select(profile);

        assertFalse(selection.isNativeEnabled());
        assertTrue(selection.getToolDescriptors().isEmpty());
        assertEquals("native_tool_descriptor_invalid", selection.getReasonCode());
    }

    /**
     * validator 接受 ACTIVE_SET 时 gate 仍委托 resolver 输出 native 路径。
     */
    @Test
    void shouldOpenGateWhenValidatorAccepts() {
        FeatureFlagService featureFlagService = mock(FeatureFlagService.class);
        when(featureFlagService.useProjectActionEvents()).thenReturn(true);
        when(featureFlagService.useProjectActionNativeTools()).thenReturn(true);
        ProjectActionValidator validator = mock(ProjectActionValidator.class);
        when(validator.validateMinimalToolDescriptorSet(ProjectActionToolDescriptors.ACTIVE_SET))
                .thenReturn(ProjectActionValidationResult.accepted());
        ChatNativeToolGate gate = new ChatNativeToolGate(featureFlagService, validator);

        ChatNativeToolSelection selection = gate.select(CapabilitySupport.SUPPORTED);

        assertTrue(selection.isNativeEnabled());
        assertEquals(ProjectActionToolDescriptors.ACTIVE_SET.size(), selection.getToolDescriptors().size());
    }
}
