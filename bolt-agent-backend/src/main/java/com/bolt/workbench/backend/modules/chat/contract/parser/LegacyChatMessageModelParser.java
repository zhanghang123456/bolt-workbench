package com.bolt.workbench.backend.modules.chat.contract.parser;

import com.bolt.workbench.backend.common.dto.ModelSelectionDto;
import com.bolt.workbench.backend.contract.parser.BoltContractMessageParser;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatMessageDto;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * 从旧聊天消息中提取最近一次用户消息携带的 model/provider marker，供归一化阶段统一决策。
 */
@Component
public class LegacyChatMessageModelParser {

    private final BoltContractMessageParser boltContractMessageParser;

    public LegacyChatMessageModelParser(BoltContractMessageParser boltContractMessageParser) {
        this.boltContractMessageParser = boltContractMessageParser;
    }

    /**
     * 只回查最近一条 user message，保持与旧 `/api/chat` 链路一致的选择来源。
     */
    public ModelSelectionDto parse(List<ChatMessageDto> messages) {
        if (messages == null || messages.isEmpty()) {
            return new ModelSelectionDto();
        }

        for (int index = messages.size() - 1; index >= 0; index--) {
            ChatMessageDto message = messages.get(index);
            if (message == null || !"user".equalsIgnoreCase(message.getRole())) {
                continue;
            }
            String content = extractTextContent(message.getContent());
            if (content != null) {
                return boltContractMessageParser.parse(content);
            }
        }
        return new ModelSelectionDto();
    }

    /**
     * 兼容字符串 content 与多 part content 两种旧前端消息结构。
     */
    private String extractTextContent(Object content) {
        if (content instanceof String text) {
            return text;
        }
        if (content instanceof List<?> parts) {
            StringBuilder builder = new StringBuilder();
            for (Object item : parts) {
                if (!(item instanceof Map<?, ?> map)) {
                    continue;
                }
                if (!"text".equals(Objects.toString(map.get("type"), null))) {
                    continue;
                }
                Object text = map.get("text");
                if (text == null) {
                    continue;
                }
                if (!builder.isEmpty()) {
                    builder.append("\n\n");
                }
                builder.append(text);
            }
            return builder.isEmpty() ? null : builder.toString();
        }
        return null;
    }
}
