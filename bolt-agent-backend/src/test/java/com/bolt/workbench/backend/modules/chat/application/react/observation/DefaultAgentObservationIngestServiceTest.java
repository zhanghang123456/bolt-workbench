package com.bolt.workbench.backend.modules.chat.application.react.observation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.chat.application.react.dispatch.AgentObservationFeedbackAssembler;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentObservationAcceptResult;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentObservationBatch;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSessionRegistry;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentStepStatus;
import com.bolt.workbench.backend.modules.chat.infrastructure.state.InMemoryAgentRunSessionRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

class DefaultAgentObservationIngestServiceTest {

    /**
     * 合法 observation 应写回当前 waiting step，并返回 COMPLETED 四态确认。
     */
    @Test
    void shouldAcceptObservationAndReturnCompletedStatus() {
        AgentRunSessionRegistry registry = new InMemoryAgentRunSessionRegistry();
        registry.create("run-1", 3).createStep(1, "plan", List.of());
        registry.find("run-1").orElseThrow().waitForObservation(1);
        DefaultAgentObservationIngestService service = new DefaultAgentObservationIngestService(
                registry,
                new AgentObservationFeedbackAssembler(new ObjectMapper()));

        AgentObservationAcceptResult result = service.ingest(AgentObservationSubmitCommand.builder()
                .runId("run-1")
                .observationBatch(AgentObservationBatch.builder()
                        .stepIndex(1)
                        .batchId("batch-1")
                        .results(List.of())
                        .build())
                .build());

        assertFalse(result.isDuplicate());
        assertEquals(AgentStepStatus.COMPLETED, result.getStepStatus());
    }

    /**
     * 相同 runId+stepIndex+batchId 再次提交时只能命中幂等确认，不能产生第二次推进。
     */
    @Test
    void shouldReturnDuplicateWhenObservationBatchReplayed() {
        AgentRunSessionRegistry registry = new InMemoryAgentRunSessionRegistry();
        registry.create("run-1", 3).createStep(1, "plan", List.of());
        registry.find("run-1").orElseThrow().waitForObservation(1);
        DefaultAgentObservationIngestService service = new DefaultAgentObservationIngestService(
                registry,
                new AgentObservationFeedbackAssembler(new ObjectMapper()));
        AgentObservationSubmitCommand command = AgentObservationSubmitCommand.builder()
                .runId("run-1")
                .observationBatch(AgentObservationBatch.builder()
                        .stepIndex(1)
                        .batchId("batch-1")
                        .results(List.of())
                        .build())
                .build();

        service.ingest(command);
        AgentObservationAcceptResult duplicate = service.ingest(command);

        assertTrue(duplicate.isDuplicate());
        assertEquals(AgentStepStatus.COMPLETED, duplicate.getStepStatus());
    }
}
