package com.bolt.workbench.backend.modules.context.domain;

import com.bolt.workbench.backend.modules.context.contract.parser.LegacyModelProviderMessageParser;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 复刻旧系统在 summary / file selection 之前的消息清洗规则，避免完整生成代码重新进入 prompt。
 */
@Component
public class MessageSanitizationPolicy {

    private static final Pattern FILE_BOLT_ACTION_PATTERN =
            Pattern.compile("(<boltAction[^>]*type=\"file\"[^>]*>)([\\s\\S]*?)(</boltAction>)");
    private static final Pattern THINK_PATTERN = Pattern.compile("<think>[\\s\\S]*?</think>");
    private static final Pattern ESCAPED_BOLT_THOUGHT_PATTERN =
            Pattern.compile("<div class=\\\\\"__boltThought__\\\\\">[\\s\\S]*?</div>");

    private final LegacyModelProviderMessageParser legacyModelProviderMessageParser;

    public MessageSanitizationPolicy(LegacyModelProviderMessageParser legacyModelProviderMessageParser) {
        this.legacyModelProviderMessageParser = legacyModelProviderMessageParser;
    }

    /**
     * 按角色应用旧清洗规则，确保用户 marker 与 assistant 内嵌大块内容不会污染后续 prompt。
     */
    public ContextMessage sanitize(ContextMessage message) {
        if (message == null) {
            return null;
        }

        Object sanitizedContent = message.getContent();
        if (message.getRole() == ContextMessageRole.USER) {
            sanitizedContent = legacyModelProviderMessageParser.removeLegacyMarkers(sanitizedContent);
        } else if (message.getRole() == ContextMessageRole.ASSISTANT && sanitizedContent instanceof String content) {
            sanitizedContent = sanitizeAssistantContent(content);
        }

        return new ContextMessage(message.getId(), message.getRole(), sanitizedContent, cloneAnnotations(message.getAnnotations()));
    }

    /**
     * 批量清洗消息列表，供 summary 与 file selection 前统一处理。
     */
    public List<ContextMessage> sanitizeAll(List<ContextMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return List.of();
        }

        List<ContextMessage> sanitizedMessages = new ArrayList<>(messages.size());
        for (ContextMessage message : messages) {
            sanitizedMessages.add(sanitize(message));
        }
        return sanitizedMessages;
    }

    private String sanitizeAssistantContent(String content) {
        String simplified = FILE_BOLT_ACTION_PATTERN.matcher(content)
                .replaceAll(result -> result.group(1) + "\n          ...\n        " + result.group(3));
        simplified = ESCAPED_BOLT_THOUGHT_PATTERN.matcher(simplified).replaceFirst("");
        return THINK_PATTERN.matcher(simplified).replaceFirst("");
    }

    private List<Object> cloneAnnotations(List<Object> annotations) {
        if (annotations == null || annotations.isEmpty()) {
            return new ArrayList<>();
        }
        return new ArrayList<>(annotations);
    }
}
