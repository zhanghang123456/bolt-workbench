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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * T07 第二阶段：Chat 主链路 native tool calling 灰度闸门 focused test。
 * 验证 SUPPORTED + flag 开 → native；UNSUPPORTED/UNKNOWN/null → 回退；flag 关 → 回退。
 */
class ChatNativeToolGateTest {

    /**
     * SUPPORTED 且 flag 开 → 闸门打开，输出 MINIMAL_SET 占位 descriptors。
     */
    @Test
    void shouldOpenGateWhenFlagEnabledAndCapabilitySupported() {
        FeatureFlagService featureFlagService = mock(FeatureFlagService.class);
        when(featureFlagService.useProjectActionNativeTools()).thenReturn(true);
        ChatNativeToolGate gate = new ChatNativeToolGate(featureFlagService);

        ModelCapabilityProfile profile = ModelCapabilityProfile.unknown("openai", "gpt-test")
                .toBuilder().toolCalling(CapabilitySupport.SUPPORTED).build();

        ChatNativeToolSelection selection = gate.select(profile);

        assertTrue(selection.isNativeEnabled());
        assertEquals(ProjectActionToolDescriptors.MINIMAL_SET.size(), selection.getToolDescriptors().size());
        assertEquals(
                ProjectActionToolDescriptors.MINIMAL_SET.get(0).getName(),
                selection.getToolDescriptors().get(0).getName());
    }

    /**
     * UNSUPPORTED 能力下 flag 即使开启也必须回退，避免下发不被支持的 tool schema。
     */
    @Test
    void shouldFallbackWhenCapabilityUnsupportedEvenIfFlagEnabled() {
        FeatureFlagService featureFlagService = mock(FeatureFlagService.class);
        when(featureFlagService.useProjectActionNativeTools()).thenReturn(true);
        ChatNativeToolGate gate = new ChatNativeToolGate(featureFlagService);

        ModelCapabilityProfile profile = ModelCapabilityProfile.unknown("openai", "gpt-test")
                .toBuilder().toolCalling(CapabilitySupport.UNSUPPORTED).build();

        ChatNativeToolSelection selection = gate.select(profile);

        assertFalse(selection.isNativeEnabled());
        assertTrue(selection.getToolDescriptors().isEmpty());
        assertSame(ChatNativeToolSelection.disabled(), selection);
    }

    /**
     * UNKNOWN 严禁被当作 SUPPORTED 补位，以防未知能力默认走 native 路径。
     */
    @Test
    void shouldFallbackWhenCapabilityUnknown() {
        FeatureFlagService featureFlagService = mock(FeatureFlagService.class);
        when(featureFlagService.useProjectActionNativeTools()).thenReturn(true);
        ChatNativeToolGate gate = new ChatNativeToolGate(featureFlagService);

        ModelCapabilityProfile profile = ModelCapabilityProfile.unknown("openai", "gpt-test");

        ChatNativeToolSelection selection = gate.select(profile);

        assertFalse(selection.isNativeEnabled());
        assertTrue(selection.getToolDescriptors().isEmpty());
    }

    /**
     * profile 为 null 时同样必须回退，保证主链路异常不会误启闸门。
     */
    @Test
    void shouldFallbackWhenProfileNull() {
        FeatureFlagService featureFlagService = mock(FeatureFlagService.class);
        when(featureFlagService.useProjectActionNativeTools()).thenReturn(true);
        ChatNativeToolGate gate = new ChatNativeToolGate(featureFlagService);

        ChatNativeToolSelection selection = gate.select((ModelCapabilityProfile) null);

        assertFalse(selection.isNativeEnabled());
        assertTrue(selection.getToolDescriptors().isEmpty());
    }

    /**
     * flag 关闭时，即使 SUPPORTED 也必须回退，灰度闸门优先级高于能力画像。
     */
    @Test
    void shouldFallbackWhenFlagDisabledEvenIfSupported() {
        FeatureFlagService featureFlagService = mock(FeatureFlagService.class);
        when(featureFlagService.useProjectActionNativeTools()).thenReturn(false);
        ChatNativeToolGate gate = new ChatNativeToolGate(featureFlagService);

        ModelCapabilityProfile profile = ModelCapabilityProfile.unknown("openai", "gpt-test")
                .toBuilder().toolCalling(CapabilitySupport.SUPPORTED).build();

        ChatNativeToolSelection selection = gate.select(profile);

        assertFalse(selection.isNativeEnabled());
        assertTrue(selection.getToolDescriptors().isEmpty());
    }

    /**
     * CapabilitySupport 重载与 profile 重载裁决结果必须一致，避免两个入口产生语义偏差。
     */
    @Test
    void shouldDelegateConsistentlyAcrossOverloads() {
        FeatureFlagService featureFlagService = mock(FeatureFlagService.class);
        when(featureFlagService.useProjectActionNativeTools()).thenReturn(true);
        ChatNativeToolGate gate = new ChatNativeToolGate(featureFlagService);

        ChatNativeToolSelection supported = gate.select(CapabilitySupport.SUPPORTED);
        ChatNativeToolSelection unsupported = gate.select(CapabilitySupport.UNSUPPORTED);
        ChatNativeToolSelection unknown = gate.select(CapabilitySupport.UNKNOWN);
        ChatNativeToolSelection nullSupport = gate.select((CapabilitySupport) null);

        assertTrue(supported.isNativeEnabled());
        assertFalse(unsupported.isNativeEnabled());
        assertFalse(unknown.isNativeEnabled());
        assertFalse(nullSupport.isNativeEnabled());
    }

    /**
     * T07 第三阶段：validator 拒绝 MINIMAL_SET 时闸门必须强制退为 disabled，避免下发不完整 descriptors。
     */
    @Test
    void shouldFallbackWhenValidatorRejectsDescriptors() {
        FeatureFlagService featureFlagService = mock(FeatureFlagService.class);
        when(featureFlagService.useProjectActionNativeTools()).thenReturn(true);
        ProjectActionValidator validator = mock(ProjectActionValidator.class);
        when(validator.validateMinimalToolDescriptorSet(ProjectActionToolDescriptors.MINIMAL_SET))
                .thenReturn(ProjectActionValidationResult.rejected("TOOL_DESCRIPTOR_INVALID", "forced reject"));
        ChatNativeToolGate gate = new ChatNativeToolGate(featureFlagService, validator);

        ModelCapabilityProfile profile = ModelCapabilityProfile.unknown("openai", "gpt-test")
                .toBuilder().toolCalling(CapabilitySupport.SUPPORTED).build();

        ChatNativeToolSelection selection = gate.select(profile);

        assertFalse(selection.isNativeEnabled());
        assertTrue(selection.getToolDescriptors().isEmpty());
    }

    /**
     * validator 接受 MINIMAL_SET 时闸门仍然走 native 路径，与未注入 validator 的 legacy 语义对齐。
     */
    @Test
    void shouldOpenGateWhenValidatorAccepts() {
        FeatureFlagService featureFlagService = mock(FeatureFlagService.class);
        when(featureFlagService.useProjectActionNativeTools()).thenReturn(true);
        ProjectActionValidator validator = mock(ProjectActionValidator.class);
        when(validator.validateMinimalToolDescriptorSet(ProjectActionToolDescriptors.MINIMAL_SET))
                .thenReturn(ProjectActionValidationResult.accepted());
        ChatNativeToolGate gate = new ChatNativeToolGate(featureFlagService, validator);

        ChatNativeToolSelection selection = gate.select(CapabilitySupport.SUPPORTED);

        assertTrue(selection.isNativeEnabled());
        assertEquals(ProjectActionToolDescriptors.MINIMAL_SET.size(), selection.getToolDescriptors().size());
    }
}
