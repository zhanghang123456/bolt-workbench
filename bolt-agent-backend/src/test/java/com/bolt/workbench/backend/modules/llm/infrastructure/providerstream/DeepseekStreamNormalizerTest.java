package com.bolt.workbench.backend.modules.llm.infrastructure.providerstream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;

class DeepseekStreamNormalizerTest {

    private final DeepseekStreamNormalizer normalizer = new DeepseekStreamNormalizer(new ObjectMapper());

    /**
     * content 与 reasoning_content 必须分离，避免思考内容混入 assistant message。
     */
    @Test
    void shouldSeparateTextAndReasoningDelta() {
        List<LlmStreamEvent> events = normalizer.normalize(Flux.just(ProviderStreamChunk.data("""
                {"choices":[{"delta":{"content":"hi","reasoning_content":"think"}}]}
                """))).collectList().block();

        assertEquals(LlmStreamEvent.Type.TEXT_DELTA, events.get(0).getType());
        assertEquals("hi", events.get(0).getDelta());
        assertEquals(LlmStreamEvent.Type.REASONING_DELTA, events.get(1).getType());
        assertEquals("think", events.get(1).getDelta());
    }

    /**
     * tool_calls arguments 只进入内部事件，不由 normalizer 直接转成前端可见状态。
     */
    @Test
    void shouldNormalizeToolCallArgumentsAndFinishReason() {
        List<LlmStreamEvent> events = normalizer.normalize(Flux.just(
                ProviderStreamChunk.data("""
                        {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call-1","function":{"name":"project_write_file","arguments":"{\\\"path"}}]}}]}
                        """),
                ProviderStreamChunk.data("""
                        {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"\\\":\\\"a.txt\\\"}"}}]},"finish_reason":"tool_calls"}]}
                        """),
                ProviderStreamChunk.done())).collectList().block();

        assertEquals(LlmStreamEvent.Type.TOOL_CALL_STARTED, events.get(0).getType());
        assertEquals("call-1", events.get(0).getToolCallId());
        assertEquals("project_write_file", events.get(0).getToolName());
        assertEquals(LlmStreamEvent.Type.TOOL_CALL_ARGUMENTS_DELTA, events.get(1).getType());
        assertEquals("{\"path", events.get(1).getArgumentsDelta());
        assertEquals(LlmStreamEvent.Type.TOOL_CALL_ARGUMENTS_DELTA, events.get(2).getType());
        assertEquals("\":\"a.txt\"}", events.get(2).getArgumentsDelta());
        assertEquals(LlmStreamEvent.Type.TOOL_CALL_COMPLETED, events.get(3).getType());
        assertEquals(LlmStreamEvent.Type.FINISH, events.get(4).getType());
        assertEquals("tool_calls", events.get(4).getFinishReason());
    }

    /**
     * provider [DONE] 不等于业务 run.completed；provider error 则归一化为内部 ERROR。
     */
    @Test
    void shouldIgnoreDoneAndMapProviderError() {
        List<LlmStreamEvent> events = normalizer.normalize(Flux.just(
                ProviderStreamChunk.done(),
                ProviderStreamChunk.error("PROVIDER_ERROR", "bad gateway"))).collectList().block();

        assertEquals(1, events.size());
        assertEquals(LlmStreamEvent.Type.ERROR, events.get(0).getType());
        assertEquals("PROVIDER_ERROR", events.get(0).getErrorCode());
        assertNull(events.get(0).getFinishReason());
    }
}
