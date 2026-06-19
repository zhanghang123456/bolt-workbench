package com.bolt.workbench.backend.modules.chat.domain.message;

import com.bolt.workbench.backend.modules.chat.domain.role.ChatMessageRole;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 表示聊天领域中的一条消息。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatMessage {

    private String id;
    private ChatMessageRole role;
    private Object content;
    private List<ChatMessagePart> parts = new ArrayList<>();
    private List<Object> annotations = new ArrayList<>();
    private List<Object> experimentalAttachments = new ArrayList<>();
    private Map<String, Object> extra = new LinkedHashMap<>();
}
