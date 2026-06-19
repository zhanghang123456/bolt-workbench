package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ExecutorHeartbeatParams;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ExecutorHeartbeatHandler {

    private final BrowserExecutorRegistry browserExecutorRegistry;

    public void handle(ExecutorHeartbeatParams params) {
        browserExecutorRegistry.heartbeat(
                params.getRunId(),
                params.getExecutorId(),
                params.getSequence(),
                Instant.now());
    }
}
