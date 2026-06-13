package com.bolt.workbench.backend.modules.chat.application;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import org.junit.jupiter.api.Test;

class DefaultChatApplicationServiceTest {

    @Test
    void shouldDefaultReactMaxStepsToFive() {
        assertEquals(50, DefaultChatApplicationService.resolveReactMaxSteps(null));
        assertEquals(50, DefaultChatApplicationService.resolveReactMaxSteps(ChatExecutionCommand.builder().build()));
        assertEquals(50, DefaultChatApplicationService.resolveReactMaxSteps(ChatExecutionCommand.builder()
                .maxLlmSteps(0)
                .build()));
    }

    @Test
    void shouldRespectExplicitPositiveReactMaxSteps() {
        assertEquals(3, DefaultChatApplicationService.resolveReactMaxSteps(ChatExecutionCommand.builder()
                .maxLlmSteps(3)
                .build()));
    }
}
