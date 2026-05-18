package com.bolt.workbench.backend.modules.chat.application;

import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.progress.ChatProgressCoordinator;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionStreamEventMapper;
import com.bolt.workbench.backend.modules.chat.domain.streamphase.ChatStreamPhase;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

/**
 * 生成 T06 协议回放所需的固定假流，专门用于验证 legacy + ProjectAction v1 wire format 并存。
 */
@Component
@RequiredArgsConstructor
public class FakeChatStreamFactory {

    private static final ChatStreamPhase RESPONSE_PHASE = new ChatStreamPhase("response");
    private static final String RESPONSE_IN_PROGRESS = "Generating Response";
    private static final String RESPONSE_COMPLETE = "Response Generated";

    private static final String FAKE_RUN_ID = "fake-run";
    private static final String FAKE_ARTIFACT_ID = "fake-artifact";
    private static final String FAKE_ACTION_ID = "fake-action";
    private static final String FAKE_FILE_PATH = "src/App.tsx";
    private static final String FAKE_FILE_CONTENT = "Fake protocol replay content";

    private final ChatStreamEventMapper chatStreamEventMapper;
    private final ChatProgressCoordinator chatProgressCoordinator;
    private final ProjectActionStreamEventMapper projectActionStreamEventMapper;

    /**
     * 输出最小必需事件序列：保留 legacy <boltArtifact>/<boltAction> token 以依赖 T06 回放测试，
     * 同时补充 ProjectAction v1 结构化事件（artifact.open → file.open → file.delta → file.close → artifact.close）。
     */
    public Flux<StreamEventDto> create(ChatExecutionCommand command) {
        String traceId = command == null || command.getRequestContext() == null
                ? null
                : command.getRequestContext().getTraceId();
        long byteLength = FAKE_FILE_CONTENT.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        List<StreamEventDto> events = List.of(
                chatProgressCoordinator.createProgressEvent(traceId, RESPONSE_PHASE, "in-progress", 5, RESPONSE_IN_PROGRESS),
                chatStreamEventMapper.token(traceId, "<boltArtifact id=\"fake-artifact\" title=\"Fake Replay\">"),
                chatStreamEventMapper.token(traceId, "<boltAction type=\"file\" filePath=\"src/App.tsx\">"),
                chatStreamEventMapper.token(traceId, FAKE_FILE_CONTENT),
                chatStreamEventMapper.token(traceId, "</boltAction></boltArtifact>"),
                projectActionStreamEventMapper.artifactOpen(traceId, FAKE_RUN_ID, FAKE_ARTIFACT_ID, 1, "Fake Replay"),
                projectActionStreamEventMapper.fileOpen(traceId, FAKE_RUN_ID, FAKE_ARTIFACT_ID, FAKE_ACTION_ID, 2, FAKE_FILE_PATH, "write"),
                projectActionStreamEventMapper.fileDelta(traceId, FAKE_RUN_ID, FAKE_ARTIFACT_ID, FAKE_ACTION_ID, 3, FAKE_FILE_CONTENT),
                projectActionStreamEventMapper.fileClose(traceId, FAKE_RUN_ID, FAKE_ARTIFACT_ID, FAKE_ACTION_ID, 4, byteLength, null),
                projectActionStreamEventMapper.artifactClose(traceId, FAKE_RUN_ID, FAKE_ARTIFACT_ID, 5),
                chatStreamEventMapper.usage(traceId, 24, 42, 66),
                chatProgressCoordinator.createProgressEvent(traceId, RESPONSE_PHASE, "complete", 6, RESPONSE_COMPLETE),
                chatStreamEventMapper.done(traceId, "stop", 24, 42, 66));
        return Flux.fromIterable(events);
    }
}
