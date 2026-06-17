package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.scheduler.Schedulers;

@Component
@Slf4j
public class DefaultToolCommandTimeoutScheduler implements ToolCommandTimeoutScheduler {

    private final Map<String, Disposable> scheduledTimeouts = new ConcurrentHashMap<>();

    @Override
    public void schedule(ToolRpcDispatchedCommand command, Runnable callback) {
        if (command == null || command.getCommandId() == null || callback == null) {
            return;
        }
        Disposable disposable = Schedulers.parallel().schedule(() -> {
                    log.warn(
                            "tool.command.timeout commandId={} runId={} stepIndex={} toolCallId={} toolName={} deadlineMs={}",
                            command.getCommandId(),
                            command.getRunId(),
                            command.getStepIndex(),
                            command.getToolCallId(),
                            command.getToolName(),
                            command.getDeadlineMs());
                    callback.run();
                },
                command.getDeadlineMs(),
                TimeUnit.MILLISECONDS);
        Disposable previous = scheduledTimeouts.put(command.getCommandId(), disposable);
        if (previous != null) {
            previous.dispose();
        }
    }

    @Override
    public void cancel(String commandId) {
        Disposable disposable = scheduledTimeouts.remove(commandId);
        if (disposable != null) {
            disposable.dispose();
        }
    }
}
