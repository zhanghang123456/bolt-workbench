package com.bolt.workbench.backend.modules.chat.api.mapper;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatRequestDto;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.normalizer.ChatRequestNormalizer;
import org.springframework.stereotype.Component;

/**
 * 在 `/api/chat` 边界负责 DTO 到归一化输入的映射，避免 controller 直接参与字段整理。
 */
@Component
public class ChatApiMapper {

    private final ChatRequestNormalizer chatRequestNormalizer;

    public ChatApiMapper(ChatRequestNormalizer chatRequestNormalizer) {
        this.chatRequestNormalizer = chatRequestNormalizer;
    }

    /**
     * 把请求体与真实请求上下文收口成应用层命令，后续 controller 只负责接线。
     */
    public ChatExecutionCommand toExecutionCommand(ChatRequestDto request, RequestContext requestContext) {
        return chatRequestNormalizer.normalize(request, requestContext);
    }
}
