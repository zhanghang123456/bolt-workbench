package com.bolt.workbench.backend.modules.context.contract.serializer;

import static org.assertj.core.api.Assertions.assertThat;

import com.bolt.workbench.backend.modules.context.contract.dto.ChatSummaryAnnotationDto;
import com.bolt.workbench.backend.modules.context.contract.dto.CodeContextAnnotationDto;
import com.bolt.workbench.backend.modules.context.domain.ChatContextSummary;
import com.bolt.workbench.backend.modules.context.domain.CodeContextBuffer;
import java.util.List;
import org.junit.jupiter.api.Test;

class ContextAnnotationMapperTest {

    private final ContextAnnotationMapper mapper = new ContextAnnotationMapper();

    @Test
    void shouldMapDomainObjectsToLegacyAnnotationDtos() {
        ChatSummaryAnnotationDto chatSummary = mapper.toChatSummaryAnnotation(new ChatContextSummary("summary", "chat-1"));
        CodeContextAnnotationDto codeContext = mapper.toCodeContextAnnotation(new CodeContextBuffer(List.of("src/App.tsx")));

        assertThat(chatSummary.getType()).isEqualTo("chatSummary");
        assertThat(chatSummary.getSummary()).isEqualTo("summary");
        assertThat(chatSummary.getChatId()).isEqualTo("chat-1");
        assertThat(codeContext.getType()).isEqualTo("codeContext");
        assertThat(codeContext.getFiles()).containsExactly("src/App.tsx");
    }
}
