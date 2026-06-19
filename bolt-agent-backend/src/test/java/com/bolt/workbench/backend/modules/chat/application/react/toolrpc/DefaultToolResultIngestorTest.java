package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSession;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSessionRegistry;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultItem;
import com.bolt.workbench.backend.modules.chat.infrastructure.state.InMemoryAgentRunSessionRegistry;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class DefaultToolResultIngestorTest {

    @Test
    void shouldLogDuplicateLateAndRejectedAtFixedLevels() {
        AgentRunSessionRegistry registry = new InMemoryAgentRunSessionRegistry();
        ToolProgressBuffer progressBuffer = new ToolProgressBuffer();
        NoopToolCommandTimeoutScheduler timeoutScheduler = new NoopToolCommandTimeoutScheduler();
        DefaultToolResultIngestor ingestor = new DefaultToolResultIngestor(registry, progressBuffer, timeoutScheduler);
        Logger logger = (Logger) LoggerFactory.getLogger(DefaultToolResultIngestor.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            AgentRunSession session = registry.create("run-1", 3);
            PendingToolCommandRegistry pending = new PendingToolCommandRegistry("run-1");
            ToolRpcDispatchedCommand command = command("run-1:step_1:tool-1:attempt_1", "tool-1");
            pending.registerStep(1, List.of(command));
            session.createStep(1, null, List.of(), Set.of("tool-1"), List.of(command.getCommandId()), pending);
            session.waitForToolResults(1);

            ToolRpcFinalCommand resultEnvelope = successCommand(command, "ok", command.getToolCallId());
            assertEquals(ToolResultIngestStatus.COMPLETED, ingestor.ingest(resultEnvelope).getStatus());
            assertEquals(ToolResultIngestStatus.DUPLICATE, ingestor.ingest(resultEnvelope).getStatus());

            AgentRunSession lateSession = registry.create("run-2", 3);
            PendingToolCommandRegistry latePending = new PendingToolCommandRegistry("run-2");
            ToolRpcDispatchedCommand lateCommand = command("run-2:step_1:tool-2:attempt_1", "tool-2");
            latePending.registerStep(1, List.of(lateCommand));
            lateSession.createStep(1, null, List.of(), Set.of("tool-2"), List.of(lateCommand.getCommandId()), latePending);
            lateSession.waitForToolResults(1);
            assertEquals(ToolResultIngestStatus.COMPLETED, ingestor.timeout(lateCommand).getStatus());
            assertEquals(ToolResultIngestStatus.LATE, ingestor.ingest(successCommand(lateCommand, "late", lateCommand.getToolCallId())).getStatus());

            AgentRunSession rejectedSession = registry.create("run-3", 3);
            PendingToolCommandRegistry rejectedPending = new PendingToolCommandRegistry("run-3");
            ToolRpcDispatchedCommand rejectedCommand = command("run-3:step_1:tool-3:attempt_1", "tool-3");
            rejectedPending.registerStep(1, List.of(rejectedCommand));
            rejectedSession.createStep(1, null, List.of(), Set.of("tool-3"), List.of(rejectedCommand.getCommandId()), rejectedPending);
            rejectedSession.waitForToolResults(1);

            ToolRpcFinalCommand rejectedEnvelope = successCommand(rejectedCommand, "bad", "tool-x");
            assertEquals(ToolResultIngestStatus.REJECTED, ingestor.ingest(rejectedEnvelope).getStatus());

            ToolRpcFinalCommand wrongResponseIdEnvelope = successCommand(rejectedCommand, "bad-id", rejectedCommand.getToolCallId())
                    .toBuilder()
                    .responseId("other-command")
                    .build();
            assertEquals(ToolResultIngestStatus.REJECTED, ingestor.ingest(wrongResponseIdEnvelope).getStatus());

            assertLogged(appender.list, "tool.result.duplicate", Level.WARN);
            assertLogged(appender.list, "tool.result.late", Level.WARN);
            assertLogged(appender.list, "tool.result.rejected", Level.ERROR);
        } finally {
            logger.detachAppender(appender);
        }
    }

    private void assertLogged(List<ILoggingEvent> events, String messagePart, Level level) {
        boolean matched = events.stream()
                .anyMatch(event -> event.getLevel().equals(level) && event.getFormattedMessage().contains(messagePart));
        if (!matched) {
            throw new AssertionError("Missing log " + messagePart + " at level " + level);
        }
    }

    private ToolRpcDispatchedCommand command(String commandId, String toolCallId) {
        return ToolRpcDispatchedCommand.builder()
                .commandId(commandId)
                .runId(commandId.startsWith("run-2") ? "run-2" : commandId.startsWith("run-3") ? "run-3" : "run-1")
                .stepIndex(1)
                .toolCallId(toolCallId)
                .toolName("project_write_file")
                .arguments(Map.of("filePath", "src/App.tsx"))
                .deadlineMs(30_000L)
                .attempt(1)
                .build();
    }

    private ToolRpcFinalCommand successCommand(ToolRpcDispatchedCommand command, String summary, String toolCallId) {
        return ToolRpcFinalCommand.builder()
                .commandId(command.getCommandId())
                .runId(command.getRunId())
                .stepIndex(command.getStepIndex())
                .toolCallId(toolCallId)
                .toolName(command.getToolName())
                .toolResult(AgentToolResultItem.builder()
                        .commandId(command.getCommandId())
                        .runId(command.getRunId())
                        .stepIndex(command.getStepIndex())
                        .toolCallId(toolCallId)
                        .toolName(command.getToolName())
                        .status("success")
                        .summary(summary)
                        .filePath("src/App.tsx")
                        .writtenFiles(List.of("src/App.tsx"))
                        .build())
                .source(ToolRpcFinalCommand.Source.ACTUAL)
                .responseId(command.getCommandId())
                .build();
    }

    private static class NoopToolCommandTimeoutScheduler implements ToolCommandTimeoutScheduler {

        @Override
        public void schedule(ToolRpcDispatchedCommand command, Runnable callback) {
        }

        @Override
        public void cancel(String commandId) {
        }
    }
}
