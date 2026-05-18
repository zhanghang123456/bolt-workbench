package com.bolt.workbench.backend.modules.chat.application.projectaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.contract.dto.stream.ProjectActionEventDto;
import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.LegacyBoltArtifactParser;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

/**
 * ChatProjectActionStreamEmitter 与主链路 token 流的真实链路 focused test：
 * 模拟 DefaultChatApplicationService.streamResponseSegments 的 `tokens -> map(accumulate) -> concatWith(emitter.emit)` 模式，
 * 断言：legacy 文本 token 原样保留 + 末尾结构化事件序列正确，并验证关闭态下 token 仍然透传、不产出结构化事件。
 */
class ChatProjectActionStreamEmitterFlowTest {

    // 真实依赖：解析器 / 校验器 / 归一化 / 事件映射器，覆盖完整解析->归一->事件的链路。
    private final LegacyBoltArtifactParser parser = new LegacyBoltArtifactParser();
    private final ProjectActionValidator validator = new ProjectActionValidator();
    private final ProjectActionNormalizer normalizer = new ProjectActionNormalizer(validator);
    private final ProjectActionStreamEventMapper mapper = new ProjectActionStreamEventMapper();

    @Test
    void enabledEmitterPreservesLegacyTokensAndAppendsProjectActionEventsAtTail() {
        // 真实 emitter（enabled=true）：构造方式与生产侧 Factory 一致。
        ChatProjectActionStreamEmitter emitter = new ChatProjectActionStreamEmitter(
                true, "trace-1", "run-1", parser, normalizer, mapper);

        // 将一个完整的 file artifact 文本拆成多个 token chunk，模拟模型流式吐 token。
        List<String> tokenChunks = Arrays.asList(
                "<boltArtifact id=\"demo\" title=\"Demo\">",
                "<boltAction type=\"file\" filePath=\"src/App.tsx\">",
                "\nconst App = () => null;\n",
                "</boltAction>",
                "</boltArtifact>");

        // 等价于 streamResponseSegments：tokens.map(accumulate).concatWith(Flux.defer(() -> emitter.emit(...)))。
        StringBuilder acc = new StringBuilder();
        List<Object> sink = Flux.fromIterable(tokenChunks)
                .map(token -> {
                    acc.append(token);
                    return (Object) token; // legacy text token 透传
                })
                .concatWith(Flux.defer(() ->
                        Flux.fromIterable(emitter.emit(acc.toString())).map(event -> (Object) event)))
                .collectList()
                .block();

        assertNotNull(sink, "主链路 collectList 不应为空");

        // 1) Legacy text token 部分原样保留且顺序一致。
        List<String> legacyTokens = new ArrayList<>();
        List<StreamEventDto> events = new ArrayList<>();
        for (Object item : sink) {
            if (item instanceof String) {
                legacyTokens.add((String) item);
            } else if (item instanceof StreamEventDto) {
                events.add((StreamEventDto) item);
            }
        }
        assertEquals(tokenChunks, legacyTokens, "legacy text token 必须按原序透传，不能被结构化事件替换");
        assertEquals(String.join("", tokenChunks), acc.toString(), "累积文本应等于全部 token 拼接");

        // 2) 末尾追加的 ProjectAction 事件序列应为 artifact.open → file.open → file.delta → file.close → artifact.close。
        List<String> eventNames = new ArrayList<>();
        for (StreamEventDto event : events) {
            assertTrue(event instanceof ProjectActionEventDto, "emitter 产物必须是 ProjectActionEventDto");
            eventNames.add(((ProjectActionEventDto) event).getEvent());
        }
        assertEquals(
                List.of("artifact.open", "file.open", "file.delta", "file.close", "artifact.close"),
                eventNames,
                "结构化事件需严格按 artifact.open→file.open→file.delta→file.close→artifact.close 顺序");

        // 3) sequence 单调递增、artifactId 一致；file.delta 携带正确文件正文。
        for (int i = 0; i < events.size(); i++) {
            ProjectActionEventDto evt = (ProjectActionEventDto) events.get(i);
            assertEquals(i + 1, evt.getSequence(), "sequence 必须从 1 起步并单调递增");
            assertEquals("demo", evt.getArtifactId(), "artifactId 必须沿用 boltArtifact 的 id");
            assertEquals("run-1", evt.getRunId(), "runId 必须与构造时一致");
            assertEquals("trace-1", evt.getTraceId(), "traceId 必须与构造时一致");
        }
        ProjectActionEventDto deltaEvent = (ProjectActionEventDto) events.get(2);
        Map<String, Object> deltaPayload = deltaEvent.getPayload();
        Object contentDelta = deltaPayload.get("contentDelta");
        assertNotNull(contentDelta, "file.delta 必须携带 contentDelta");
        assertTrue(
                ((String) contentDelta).contains("const App = () => null;"),
                "file.delta 内应包含模型吐出的文件正文");
    }

    @Test
    void disabledEmitterStillLetsLegacyTokensFlowAndProducesNoEvents() {
        // 关闭态：与 Factory 在 flag/chatMode 不满足时返回 disabled() 的行为一致。
        ChatProjectActionStreamEmitter emitter = ChatProjectActionStreamEmitter.disabled();
        assertFalse(emitter.isEnabled(), "disabled() 必须返回非启用 emitter");

        List<String> tokenChunks = Arrays.asList(
                "<boltArtifact id=\"demo\">",
                "<boltAction type=\"file\" filePath=\"a.txt\">x</boltAction>",
                "</boltArtifact>");

        StringBuilder acc = new StringBuilder();
        List<Object> sink = Flux.fromIterable(tokenChunks)
                .map(token -> {
                    acc.append(token);
                    return (Object) token;
                })
                .concatWith(Flux.defer(() ->
                        Flux.fromIterable(emitter.emit(acc.toString())).map(event -> (Object) event)))
                .collectList()
                .block();

        assertNotNull(sink);
        // 关闭态：sink 中只剩 legacy text token，不应混入任何结构化事件。
        assertEquals(tokenChunks.size(), sink.size(), "关闭态不应附加结构化事件");
        for (int i = 0; i < tokenChunks.size(); i++) {
            assertEquals(tokenChunks.get(i), sink.get(i), "关闭态下 token 必须原样透传");
        }
        assertTrue(emitter.closeOpenArtifacts().isEmpty(), "关闭态尾部清理也应为空");
    }
}
