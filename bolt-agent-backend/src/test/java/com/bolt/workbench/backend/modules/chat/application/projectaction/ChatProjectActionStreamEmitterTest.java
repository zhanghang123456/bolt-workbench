package com.bolt.workbench.backend.modules.chat.application.projectaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.bolt.workbench.backend.contract.dto.stream.ProjectActionEventDto;
import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.LegacyBoltArtifactParser;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * ChatProjectActionStreamEmitter 单元测试：覆盖开关、发射、去重、增量、拒绝与总开关闭合。
 */
class ChatProjectActionStreamEmitterTest {

    private final LegacyBoltArtifactParser parser = new LegacyBoltArtifactParser();
    private final ProjectActionValidator validator = new ProjectActionValidator();
    private final ProjectActionNormalizer normalizer = new ProjectActionNormalizer(validator);
    private final ProjectActionStreamEventMapper mapper = new ProjectActionStreamEventMapper();

    private ChatProjectActionStreamEmitter enabledEmitter() {
        return new ChatProjectActionStreamEmitter(true, "trace-1", "run-1", parser, normalizer, mapper);
    }

    @Test
    void disabledEmitterAlwaysReturnsEmpty() {
        ChatProjectActionStreamEmitter emitter = ChatProjectActionStreamEmitter.disabled();
        assertTrue(emitter.emit("<boltArtifact id=\"x\"><boltAction type=\"file\" filePath=\"a.txt\">hi</boltAction></boltArtifact>").isEmpty());
        assertTrue(emitter.closeOpenArtifacts().isEmpty());
    }

    @Test
    void emitFileArtifactProducesOpenDeltaCloseAndArtifactClose() {
        ChatProjectActionStreamEmitter emitter = enabledEmitter();
        String text = "<boltArtifact id=\"demo\" title=\"Pkg\">"
                + "<boltAction type=\"file\" filePath=\"src/App.tsx\">\nhello\n</boltAction>"
                + "</boltArtifact>";
        List<StreamEventDto> events = emitter.emit(text);
        // artifact.open + file.open + file.delta + file.close + artifact.close = 5 events
        assertEquals(5, events.size());
        List<String> names = projectActionEventNames(events);
        assertEquals(List.of("artifact.open", "file.open", "file.delta", "file.close", "artifact.close"), names);
        // sequence 递增
        for (int i = 0; i < events.size(); i++) {
            assertEquals(i + 1, ((ProjectActionEventDto) events.get(i)).getSequence());
            assertEquals("demo", ((ProjectActionEventDto) events.get(i)).getArtifactId());
        }
        // file.delta payload 包含剩余内容
        Map<String, Object> deltaPayload = ((ProjectActionEventDto) events.get(2)).getPayload();
        assertEquals("hello", deltaPayload.get("contentDelta"));
    }

    @Test
    void duplicateEmitDoesNotRepeatEvents() {
        ChatProjectActionStreamEmitter emitter = enabledEmitter();
        String text = "<boltArtifact id=\"demo\">"
                + "<boltAction type=\"file\" filePath=\"a.txt\">x</boltAction>"
                + "</boltArtifact>";
        List<StreamEventDto> first = emitter.emit(text);
        List<StreamEventDto> second = emitter.emit(text);
        assertEquals(5, first.size());
        assertTrue(second.isEmpty(), "重复调用 emit 应不重发事件");
    }

    @Test
    void incrementalArtifactDeliversAcceptedActionInSecondCall() {
        ChatProjectActionStreamEmitter emitter = enabledEmitter();
        // 第一个 segment：action 未闭合，只应发 artifact.open
        String partial = "<boltArtifact id=\"demo\">"
                + "<boltAction type=\"file\" filePath=\"a.txt\">partial";
        List<StreamEventDto> step1 = emitter.emit(partial);
        assertEquals(1, step1.size());
        assertEquals("artifact.open", ((ProjectActionEventDto) step1.get(0)).getEvent());

        // 第二个 segment：artifact + action 同时闭合，应发 file.open + file.delta + file.close + artifact.close
        String full = partial + " done</boltAction></boltArtifact>";
        List<StreamEventDto> step2 = emitter.emit(full);
        List<String> names = projectActionEventNames(step2);
        assertEquals(List.of("file.open", "file.delta", "file.close", "artifact.close"), names);
    }

    @Test
    void rejectedActionEmitsActionErrorOnce() {
        ChatProjectActionStreamEmitter emitter = enabledEmitter();
        String text = "<boltArtifact id=\"demo\">"
                + "<boltAction type=\"shell\">rm -rf /</boltAction>"
                + "</boltArtifact>";
        List<StreamEventDto> events = emitter.emit(text);
        // artifact.open + action.error + artifact.close
        assertEquals(3, events.size());
        ProjectActionEventDto errorEvent = (ProjectActionEventDto) events.get(1);
        assertEquals("action.error", errorEvent.getEvent());
        assertEquals(ProjectActionValidator.CODE_COMMAND_HIGH_RISK, errorEvent.getPayload().get("code"));

        // 重复发 → 不再产生新事件
        assertTrue(emitter.emit(text).isEmpty());
    }

    /**
     * 模型偶发输出孤立 action 时，后端应包裹为 synthetic artifact 后继续发 typed events。
     */
    @Test
    void standaloneBoltActionIsWrappedAsSyntheticArtifact() {
        ChatProjectActionStreamEmitter emitter = enabledEmitter();
        String text = "<boltAction type=\"file\" filePath=\"a.txt\">hello</boltAction>";

        List<StreamEventDto> events = emitter.emit(text);

        assertEquals(5, events.size());
        assertEquals(List.of("artifact.open", "file.open", "file.delta", "file.close", "artifact.close"),
                projectActionEventNames(events));
        ProjectActionEventDto artifactOpen = (ProjectActionEventDto) events.get(0);
        assertEquals("synthetic-recovered-actions", artifactOpen.getArtifactId());
    }

    @Test
    void closeOpenArtifactsEmitsCloseForUnclosedArtifactsOnly() {
        ChatProjectActionStreamEmitter emitter = enabledEmitter();
        // 仅发 artifact.open（action 未闭合）
        emitter.emit("<boltArtifact id=\"demo\">"
                + "<boltAction type=\"file\" filePath=\"a.txt\">partial");
        List<StreamEventDto> tail = emitter.closeOpenArtifacts();
        assertEquals(1, tail.size());
        assertEquals("artifact.close", ((ProjectActionEventDto) tail.get(0)).getEvent());
        // 再调用 → 空
        assertTrue(emitter.closeOpenArtifacts().isEmpty());
    }

    @Test
    void factoryGatesByFeatureFlagAndChatMode() {
        StubFeatureFlagService flags = new StubFeatureFlagService();
        ChatProjectActionStreamEmitterFactory factory =
                new ChatProjectActionStreamEmitterFactory(parser, normalizer, mapper, flags);

        // 总开关关 → 禁用
        flags.events = false;
        flags.legacy = true;
        assertTrue(asEmitter(factory.create("t", "r", "build")).isEnabled() == false);

        // legacy 开关关 → 禁用
        flags.events = true;
        flags.legacy = false;
        assertTrue(factory.create("t", "r", "build").isEnabled() == false);

        // discuss 模式 → 禁用
        flags.events = true;
        flags.legacy = true;
        assertTrue(factory.create("t", "r", "discuss").isEnabled() == false);

        // build 模式 + 双开关 → 启用
        ChatProjectActionStreamEmitter emitter = factory.create("t", "r", "build");
        assertTrue(emitter.isEnabled());
        // chatMode 空 → 默认 build
        assertTrue(factory.create("t", "r", null).isEnabled());
        assertTrue(factory.create("t", "r", "  ").isEnabled());
    }

    private static ChatProjectActionStreamEmitter asEmitter(Object value) {
        return (ChatProjectActionStreamEmitter) value;
    }

    private static List<String> projectActionEventNames(List<StreamEventDto> events) {
        List<String> names = new ArrayList<>();
        for (StreamEventDto event : events) {
            assertNotNull(event);
            assertSame(ProjectActionEventDto.class, event.getClass(), "产出事件应为 ProjectActionEventDto");
            names.add(((ProjectActionEventDto) event).getEvent());
        }
        return names;
    }

    /**
     * 轻量状态 stub：避免引入 Mockito 依赖，只需覆盖 ProjectAction 相关的 4 个方法。
     */
    private static final class StubFeatureFlagService
            extends com.bolt.workbench.backend.common.flag.FeatureFlagService {
        boolean events;
        boolean legacy;

        StubFeatureFlagService() {
            super(new com.bolt.workbench.backend.common.flag.FeatureRoutePolicy(
                    new com.bolt.workbench.backend.config.FeatureFlagConfig()));
        }

        @Override
        public boolean useProjectActionEvents() {
            return events;
        }

        @Override
        public boolean useProjectActionLegacyNormalize() {
            return legacy;
        }
    }

    // 占位避免 unused
    @SuppressWarnings("unused")
    private static final Map<String, Object> UNUSED = new HashMap<>();
}
