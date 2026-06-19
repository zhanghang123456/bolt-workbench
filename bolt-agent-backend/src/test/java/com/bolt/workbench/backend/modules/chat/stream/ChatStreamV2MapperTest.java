package com.bolt.workbench.backend.modules.chat.stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ChatStreamV2MapperTest {

    private final ChatStreamV2Mapper mapper = new ChatStreamV2Mapper();

    /**
     * 验证事件枚举覆盖契约要求的前端可见集合，并允许 debug reasoning.delta 显式存在。
     */
    @Test
    void shouldExposeContractEventTypes() {
        assertTrue(Arrays.stream(ChatStreamEventType.values()).anyMatch(type -> type.getWireName().equals("run.started")));
        assertTrue(Arrays.stream(ChatStreamEventType.values()).anyMatch(type -> type.getWireName().equals("project.action.file.delta")));
        assertEquals(ChatStreamEventType.MESSAGE_COMPLETED, ChatStreamEventType.fromWireName("message.completed"));
    }

    /**
     * mapper 默认补齐 protocolVersion=2，避免后续调用方重复拼基础字段。
     */
    @Test
    void shouldMapMessageDeltaWithProtocolVersion() {
        ChatStreamEvent event = mapper.messageDelta("assistant-1", "hello");

        assertEquals(ChatStreamEventType.MESSAGE_DELTA, event.getType());
        assertEquals(2, event.getData().get("protocolVersion"));
        assertEquals("assistant-1", event.getData().get("messageId"));
        assertEquals("hello", event.getData().get("delta"));
    }

    /**
     * run.failed 仅暴露安全错误摘要，不包含 provider raw error 或堆栈。
     */
    @Test
    void shouldMapRunFailedWithSafeFields() {
        ChatStreamEvent event = mapper.runFailed("run-1", "PROVIDER_ERROR", "Provider unavailable", true);

        assertEquals(ChatStreamEventType.RUN_FAILED, event.getType());
        assertEquals(Map.of(
                "protocolVersion", 2,
                "runId", "run-1",
                "code", "PROVIDER_ERROR",
                "message", "Provider unavailable",
                "recoverable", true), event.getData());
    }

    /**
     * step 事件中的 stepStatus 必须只落四态，避免重新引入额外中间态名称。
     */
    @Test
    void shouldMapAgentStepStatusesUsingFourStateOnly() {
        ChatStreamEvent created = mapper.agentStepCreated("run-1", 1);
        ChatStreamEvent waiting = mapper.agentStepWaitingForToolResults("run-1", 1, 2);
        ChatStreamEvent received = mapper.agentStepToolResultsReceived("run-1", 1);
        ChatStreamEvent failed = mapper.agentStepFailed("run-1", 1, "runtime_error", "runtime_error");

        assertEquals(ChatStreamEventType.AGENT_STEP_WAITING_TOOL_RESULTS, waiting.getType());
        assertEquals(ChatStreamEventType.AGENT_STEP_TOOL_RESULTS_RECEIVED, received.getType());
        assertEquals("CREATED", created.getData().get("stepStatus"));
        assertEquals("WAITING_FOR_OBSERVATION", waiting.getData().get("stepStatus"));
        assertEquals("COMPLETED", received.getData().get("stepStatus"));
        assertEquals("FAILED", failed.getData().get("stepStatus"));
        assertEquals("run-1", created.getData().get("runId"));
        assertEquals("run-1", waiting.getData().get("runId"));
        assertEquals("run-1", received.getData().get("runId"));
        assertEquals("run-1", failed.getData().get("runId"));
    }
}
