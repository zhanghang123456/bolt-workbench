package com.bolt.workbench.backend.modules.context.contract.serializer;

import com.bolt.workbench.backend.modules.context.contract.dto.ChatSummaryAnnotationDto;
import com.bolt.workbench.backend.modules.context.contract.dto.CodeContextAnnotationDto;
import com.bolt.workbench.backend.modules.context.domain.ChatContextSummary;
import com.bolt.workbench.backend.modules.context.domain.CodeContextBuffer;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 负责在领域对象与旧 annotation DTO 之间做单点映射，避免字段名在多处重复拼装。
 */
@Component
public class ContextAnnotationMapper {

    /**
     * 写回 `chatSummary` annotation 时复用旧字段名，确保旧前端无需适配。
     */
    public ChatSummaryAnnotationDto toChatSummaryAnnotation(ChatContextSummary chatContextSummary) {
        if (chatContextSummary == null) {
            return null;
        }
        return new ChatSummaryAnnotationDto("chatSummary", chatContextSummary.getSummary(), chatContextSummary.getChatId());
    }

    /**
     * 写回 `codeContext` annotation 时复用旧字段名，并保持 relative path 文件列表。
     */
    public CodeContextAnnotationDto toCodeContextAnnotation(CodeContextBuffer codeContextBuffer) {
        if (codeContextBuffer == null) {
            return null;
        }
        List<String> files = codeContextBuffer.getFiles() == null ? List.of() : List.copyOf(codeContextBuffer.getFiles());
        return new CodeContextAnnotationDto("codeContext", files);
    }
}
