package com.bolt.workbench.backend.modules.chat.application.projectaction;

import com.bolt.workbench.backend.common.flag.FeatureFlagService;
import com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode;
import com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.LegacyBoltArtifactParser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 产出 per-stream {@link ChatProjectActionStreamEmitter} 的唯一入口。
 * 集中检查 feature flag 与 chatMode 闸门，避免调用方反复拼接。
 */
@Component
@RequiredArgsConstructor
public class ChatProjectActionStreamEmitterFactory {

    private final LegacyBoltArtifactParser parser;
    private final ProjectActionNormalizer normalizer;
    private final ProjectActionStreamEventMapper mapper;
    private final FeatureFlagService featureFlagService;

    /**
     * 根据运行环境决定是否启用发射：
     * 　- 任一 feature flag 关闭 → 返回全 no-op，与 legacy 上下文不变。
     * 　- chatMode 不是 build → 禁用，与契约 “discuss 默认不产生 projectAction” 一致。
     */
    public ChatProjectActionStreamEmitter create(String traceId, String runId, String chatMode) {
        boolean enabled = featureFlagService.useProjectActionEvents()
                && featureFlagService.useProjectActionLegacyNormalize()
                && isBuildMode(chatMode);
        if (!enabled) {
            return ChatProjectActionStreamEmitter.disabled();
        }
        return new ChatProjectActionStreamEmitter(true, traceId, runId, parser, normalizer, mapper);
    }

    /**
     * chatMode 空 / 不可识别一律视为 build，与 {@link ChatMode#resolveValue} 默认语义一致。
     */
    private boolean isBuildMode(String chatMode) {
        String resolved = chatMode == null || chatMode.isBlank() ? ChatMode.DEFAULT_VALUE : chatMode;
        return ChatMode.DEFAULT_VALUE.equalsIgnoreCase(resolved);
    }
}
