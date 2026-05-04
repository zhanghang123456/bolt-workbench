package com.bolt.workbench.backend.modules.chat.domain.conversation;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Conversation 领域标识，隔离持久化主键细节。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatConversationId {

    private String value;

    public static ChatConversationId fromLong(Long id) {
        return id == null ? null : new ChatConversationId(String.valueOf(id));
    }

    public Long asLong() {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
