package com.bolt.workbench.backend.modules.chat.application.react.prompt;

import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptMessage;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptRole;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolCall;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Field;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LlmToolHistoryCompactorTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private LlmToolHistoryCompactor compactor;

    @BeforeEach
    void setUp() throws Exception {
        compactor = new LlmToolHistoryCompactor(objectMapper);
        setField("enabled", true);
        setField("maxToolResultChars", 80);
        setField("maxCommandStdoutChars", 40);
        setField("maxCommandStderrChars", 50);
        setField("maxUnknownToolFieldChars", 30);
    }

    @Test
    void shouldRemoveProjectWriteFileContentFromArguments() throws Exception {
        String content = "line one\nline two\nsecret implementation body";
        LlmPrompt compacted = compactor.compact(new LlmPrompt(null, List.of(
                LlmPromptMessage.assistantToolCalls(null, List.of(LlmToolCall.builder()
                        .toolCallId("call-1")
                        .toolName("project_write_file")
                        .argumentsJson("""
                                {"filePath":"src/App.tsx","content":"%s"}
                                """.formatted(content.replace("\n", "\\n")))
                        .build())))));

        String arguments = compacted.getMessages().get(0).getToolCalls().get(0).getArgumentsJson();
        JsonNode node = objectMapper.readTree(arguments);

        assertEquals("src/App.tsx", node.get("filePath").asText());
        assertFalse(node.has("content"));
        assertEquals(3, node.get("contentLines").asInt());
        assertTrue(node.get("contentBytes").asInt() > 0);
        assertTrue(node.get("contentHash").asText().startsWith("sha256:"));
        assertFalse(arguments.contains("secret implementation body"));
    }

    @Test
    void shouldSummarizeCommandOutputWithDiagnosticsAndHeadTail() throws Exception {
        String stdout = "installing\n" + "x".repeat(100) + "\nTests failed: 1 failed, 3 passed";
        String stderr = "line before\nsrc/App.tsx:42:13 - error TS2304: Cannot find name 'foo'.\nline after\n" + "y".repeat(100);
        LlmPrompt compacted = compactor.compact(new LlmPrompt(null, List.of(
                LlmPromptMessage.toolResult(LlmToolResult.builder()
                        .toolCallId("call-2")
                        .toolName("project_run_command")
                        .error(true)
                        .text(objectMapper.writeValueAsString(java.util.Map.of(
                                "status", "error",
                                "exitCode", 1,
                                "summary", "Command failed",
                                "stdoutPreview", stdout,
                                "stderrPreview", stderr)))
                        .build()))));

        String text = compacted.getMessages().get(0).getToolResult().getText();
        JsonNode node = objectMapper.readTree(text);

        assertEquals(1, node.get("exitCode").asInt());
        assertTrue(node.get("truncated").asBoolean());
        assertTrue(node.has("stdoutHead"));
        assertTrue(node.has("stdoutTail"));
        assertTrue(node.has("stderrHead"));
        assertTrue(node.has("stderrTail"));
        assertTrue(node.get("stdoutOmittedChars").asInt() > 0);
        assertTrue(node.get("stderrOmittedChars").asInt() > 0);
        assertTrue(node.get("diagnostics").toString().contains("Cannot find name 'foo'"));
        assertFalse(text.contains(stdout));
        assertFalse(text.contains(stderr));
    }

    @Test
    void shouldFallbackTruncateUnknownAndNonJsonArguments() {
        LlmPrompt compacted = compactor.compact(new LlmPrompt(null, List.of(
                LlmPromptMessage.assistantToolCalls(null, List.of(LlmToolCall.builder()
                        .toolCallId("call-3")
                        .toolName("unknown_tool")
                        .argumentsJson("not-json " + "z".repeat(100))
                        .build())))));

        String arguments = compacted.getMessages().get(0).getToolCalls().get(0).getArgumentsJson();

        assertTrue(arguments.contains("non-JSON text truncated"));
        assertTrue(arguments.contains("omittedChars"));
        assertFalse(arguments.contains("z".repeat(80)));
    }

    @Test
    void shouldFoldEarlierToolHistoryAndKeepLatestPairStructured() {
        LlmPrompt compacted = compactor.compact(new LlmPrompt(null, List.of(
                writeCall("old-call", "src/Old.ts", "old full content"),
                writeResult("old-call", "success", "Wrote src/Old.ts"),
                LlmPromptMessage.text(LlmPromptRole.USER, "continue"),
                writeCall("new-call", "src/New.ts", "new full content"),
                writeResult("new-call", "success", "Wrote src/New.ts"))));

        assertEquals(4, compacted.getMessages().size());
        LlmPromptMessage summary = compacted.getMessages().get(1);
        assertEquals(LlmPromptRole.ASSISTANT, summary.getRole());
        assertTrue(summary.getContent().contains("Earlier tool activity summary"));
        assertTrue(summary.getContent().contains("old-call"));
        assertFalse(summary.getContent().contains("old full content"));

        LlmPromptMessage latestCall = compacted.getMessages().get(2);
        LlmPromptMessage latestResult = compacted.getMessages().get(3);
        assertNotNull(latestCall.getToolCalls());
        assertEquals("new-call", latestCall.getToolCalls().get(0).getToolCallId());
        assertEquals("new-call", latestResult.getToolResult().getToolCallId());
        assertFalse(latestCall.getToolCalls().get(0).getArgumentsJson().contains("new full content"));
    }

    private LlmPromptMessage writeCall(String id, String path, String content) {
        return LlmPromptMessage.assistantToolCalls(null, List.of(LlmToolCall.builder()
                .toolCallId(id)
                .toolName("project_write_file")
                .argumentsJson("""
                        {"filePath":"%s","content":"%s"}
                        """.formatted(path, content))
                .build()));
    }

    private LlmPromptMessage writeResult(String id, String status, String summary) {
        return LlmPromptMessage.toolResult(LlmToolResult.builder()
                .toolCallId(id)
                .toolName("project_write_file")
                .error(!"success".equals(status))
                .text("""
                        {"status":"%s","summary":"%s"}
                        """.formatted(status, summary))
                .build());
    }

    private void setField(String name, Object value) throws Exception {
        Field field = LlmToolHistoryCompactor.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(compactor, value);
    }
}
