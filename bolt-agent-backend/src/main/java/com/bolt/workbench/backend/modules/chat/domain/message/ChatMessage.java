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
 * 表达 Chat 领域内的最小消息结构，保留原始内容与扩展字段供后续编排继续消费。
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
