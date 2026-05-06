package com.bolt.workbench.backend.modules.llm.infrastructure.cache;

import com.bolt.workbench.backend.modules.llm.application.prompt.PromptResolutionCommand;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.TreeSet;

/**
 * 统一生成 Prompt cache key，避免调用点自行拼接。
 */
public class PromptCacheKeyPolicy {

    public String resolutionKey(PromptResolutionCommand command) {
        String featureFlags = String.join(",", new TreeSet<>(command.featureFlags()));
        String raw = String.join("|",
                value(command.templateId() == null ? null : command.templateId().value()),
                value(command.templateType() == null ? null : command.templateType().name()),
                value(command.chatMode()),
                value(command.provider()),
                value(command.model()),
                value(command.locale()),
                value(command.environment()),
                featureFlags,
                value(command.runId()),
                value(command.conversationId()));
        return "bolt:prompt:resolution:" + sha256(raw);
    }

    public String templatePrefix(String templateKey) {
        return "bolt:prompt:template:" + templateKey;
    }

    private String value(String value) {
        return value == null ? "" : value;
    }

    private String sha256(String content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 not available", exception);
        }
    }
}
