package com.bolt.workbench.backend.modules.chat.infrastructure.tool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.domain.tool.ChatToolInvocation;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NoopToolInvocationCoordinatorTest {

    /**
     * noop 工具协调器必须返回空流，避免默认占位逻辑污染普通聊天输出。
     */
    @Test
    void shouldReturnEmptyFluxForNoopCoordinator() {
        NoopToolInvocationCoordinator coordinator = new NoopToolInvocationCoordinator();

        var events = coordinator.coordinate(
                        ChatExecutionCommand.builder().providerName("OpenAI").build(),
                        new ChatToolInvocation("call-1", "write_file", Map.of("path", "src/App.tsx")))
                .collectList()
                .block();

        assertTrue(events.isEmpty());
    }

    /**
     * legacy bridge 当前只回显最小占位结构，不尝试执行任何 MCP 逻辑。
     */
    @Test
    void shouldReturnNoopPlaceholderFromLegacyBridge() {
        LegacyMcpToolBridge bridge = new LegacyMcpToolBridge();

        Object result = bridge.execute(new ChatToolInvocation("call-2", "list_files", Map.of()));

        assertTrue(result instanceof Map<?, ?>);
        assertEquals("call-2", ((Map<?, ?>) result).get("toolCallId"));
        assertEquals("list_files", ((Map<?, ?>) result).get("toolName"));
        assertEquals("noop", ((Map<?, ?>) result).get("status"));
    }
}
