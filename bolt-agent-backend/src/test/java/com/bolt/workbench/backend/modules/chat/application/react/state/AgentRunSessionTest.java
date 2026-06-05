package com.bolt.workbench.backend.modules.chat.application.react.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class AgentRunSessionTest {

    /**
     * step 从创建到等待 observation 再到完成，必须只使用四态中的合法值。
     */
    @Test
    void shouldUseFourStateOnlyDuringObservationFlow() {
        AgentRunSession session = new AgentRunSession("run-1", 3);
        session.createStep(1, "plan", List.of());

        assertEquals(AgentStepStatus.CREATED, session.getStep(1).getStatus());

        session.waitForObservation(1);
        assertEquals(AgentStepStatus.WAITING_FOR_OBSERVATION, session.getStep(1).getStatus());

        AgentObservationAcceptResult acceptResult = session.acceptObservation(
                AgentObservationBatch.builder()
                        .stepIndex(1)
                        .batchId("batch-1")
                        .results(List.of())
                        .build(),
                "done");

        assertFalse(acceptResult.isDuplicate());
        assertEquals(AgentStepStatus.COMPLETED, session.getStep(1).getStatus());
    }

    /**
     * 重复 observation 只能确认幂等命中，不能再次推进当前 step。
     */
    @Test
    void shouldDeduplicateObservationByRunStepAndBatch() {
        AgentRunSession session = new AgentRunSession("run-1", 3);
        session.createStep(1, "plan", List.of());
        session.waitForObservation(1);

        AgentObservationBatch batch = AgentObservationBatch.builder()
                .stepIndex(1)
                .batchId("batch-1")
                .results(List.of())
                .build();

        AgentObservationAcceptResult first = session.acceptObservation(batch, "done");
        AgentObservationAcceptResult second = session.acceptObservation(batch, "done");

        assertFalse(first.isDuplicate());
        assertTrue(second.isDuplicate());
        assertEquals(AgentStepStatus.COMPLETED, second.getStepStatus());
    }

    /**
     * 运行异常时当前 step 必须落到 FAILED，不允许额外中间态残留。
     */
    @Test
    void shouldFailCurrentStepUsingFailedStatusOnly() {
        AgentRunSession session = new AgentRunSession("run-1", 3);
        session.createStep(1, "plan", List.of());

        session.failRun(1, AgentStopReason.RUNTIME_ERROR, "runtime_error", "boom");

        assertEquals(AgentStepStatus.FAILED, session.getStep(1).getStatus());
        assertEquals(AgentStopReason.RUNTIME_ERROR, session.getRunState().getStopReason());
    }
}
