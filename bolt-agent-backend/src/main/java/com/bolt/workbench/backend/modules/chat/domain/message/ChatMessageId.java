package com.bolt.workbench.backend.modules.chat.domain.message;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Message 领域标识，隔离持久化主键细节。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatMessageId {

    private String value;

    public static ChatMessageId fromLong(Long id) {
        return id == null ? null : new ChatMessageId(String.valueOf(id));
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
