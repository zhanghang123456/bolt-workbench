package com.bolt.workbench.backend.modules.chat.application.react;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.chat.application.react.context.ToolHistoryCompactionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptMessage;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptRole;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolCall;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LlmToolHistoryCompactorTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private LlmToolHistoryCompactor compactor;
    private ToolHistoryCompactionOptions options;

    @BeforeEach
    void setUp() {
        compactor = new LlmToolHistoryCompactor(objectMapper);
        options = new ToolHistoryCompactionOptions(3, 32);
    }

    @Test
    void recentThreeToolStepsPreserveRawSmallWriteFileContent() {
        LlmPrompt compacted = compactor.compact(
                new LlmPrompt(null, List.of(
                        writeCall("older", "src/Older.ts", "older content that should be summarized"),
                        writeResult("older", "src/Older.ts", "Wrote older"),
                        writeCall("recent-1", "src/One.ts", "one"),
                        writeResult("recent-1", "src/One.ts", "Wrote one"),
                        writeCall("recent-2", "src/Two.ts", "two"),
                        writeResult("recent-2", "src/Two.ts", "Wrote two"),
                        writeCall("recent-3", "src/Three.ts", "three"),
                        writeResult("recent-3", "src/Three.ts", "Wrote three"))),
                options);

        List<LlmPromptMessage> recentCalls = compacted.getMessages().stream()
                .filter(message -> message.getToolCalls() != null && !message.getToolCalls().isEmpty())
                .toList();
        assertEquals(3, recentCalls.size());
        assertEquals("one", readJson(recentCalls.get(0).getToolCalls().get(0).getArgumentsJson()).get("content").asText());
        assertEquals("two", readJson(recentCalls.get(1).getToolCalls().get(0).getArgumentsJson()).get("content").asText());
        assertEquals("three", readJson(recentCalls.get(2).getToolCalls().get(0).getArgumentsJson()).get("content").asText());

        String summary = compacted.getMessages().stream()
                .filter(message -> message.getRole() == LlmPromptRole.ASSISTANT && message.getContent() != null)
                .map(LlmPromptMessage::getContent)
                .filter(content -> content.contains("Earlier tool activity summary"))
                .findFirst()
                .orElseThrow();
        assertTrue(summary.contains("src/Older.ts"));
        assertFalse(summary.contains("older content that should be summarized"));
    }

    @Test
    void recentLargeWriteFileContentIsSummarizedByByteThreshold() {
        String content = "line-1\n" + "x".repeat(80) + "\nline-3";
        LlmPrompt compacted = compactor.compact(
                new LlmPrompt(null, List.of(writeCall("call-1", "src/App.tsx", content))),
                options);

        JsonNode node = readJson(compacted.getMessages().get(0).getToolCalls().get(0).getArgumentsJson());
        assertFalse(node.has("content"));
        assertTrue(node.has("contentHead"));
        assertTrue(node.has("contentTail"));
        assertTrue(node.has("contentHash"));
        assertTrue(node.get("contentBytes").asInt() > 32);
    }

    @Test
    void olderWriteFileContentIsSummarized() {
        LlmPrompt compacted = compactor.compact(
                new LlmPrompt(null, List.of(
                        writeCall("older", "src/Old.ts", "old content should disappear"),
                        writeResult("older", "src/Old.ts", "Wrote old"),
                        writeCall("recent-1", "src/A.ts", "a"),
                        writeResult("recent-1", "src/A.ts", "Wrote a"),
                        writeCall("recent-2", "src/B.ts", "b"),
                        writeResult("recent-2", "src/B.ts", "Wrote b"),
                        writeCall("recent-3", "src/C.ts", "c"),
                        writeResult("recent-3", "src/C.ts", "Wrote c"))),
                options);

        String summary = compacted.getMessages().stream()
                .filter(message -> message.getRole() == LlmPromptRole.ASSISTANT && message.getContent() != null)
                .map(LlmPromptMessage::getContent)
                .filter(content -> content.contains("Earlier tool activity summary"))
                .findFirst()
                .orElseThrow();
        assertTrue(summary.contains("path=src/Old.ts"));
        assertFalse(summary.contains("old content should disappear"));
    }

    @Test
    void projectReadFileContentFollowsThresholdRules() {
        LlmPrompt compacted = compactor.compact(
                new LlmPrompt(null, List.of(
                        readResult("small", "src/Small.ts", "tiny"),
                        readResult("large", "src/Large.ts", "z".repeat(96)))),
                options);

        JsonNode small = readJson(compacted.getMessages().get(0).getToolResult().getText());
        JsonNode large = readJson(compacted.getMessages().get(1).getToolResult().getText());
        assertEquals("tiny", small.get("content").asText());
        assertFalse(large.has("content"));
        assertTrue(large.has("contentHead"));
        assertTrue(large.has("contentTail"));
        assertTrue(large.has("contentHash"));
    }

    @Test
    void runCommandLongStdoutAndStderrAreSummarized() {
        String stdout = "build started\n" + "a".repeat(96) + "\nDone";
        String stderr = "warning\n" + "b".repeat(96) + "\nerror: failed";
        LlmPrompt compacted = compactor.compact(
                new LlmPrompt(null, List.of(commandResult("cmd-1", stdout, stderr))),
                options);

        JsonNode node = readJson(compacted.getMessages().get(0).getToolResult().getText());
        assertTrue(node.get("truncated").asBoolean());
        assertTrue(node.has("stdoutHead"));
        assertTrue(node.has("stdoutTail"));
        assertTrue(node.has("stderrHead"));
        assertTrue(node.has("stderrTail"));
        assertNotNull(node.get("diagnostics"));
    }

    private LlmPromptMessage writeCall(String id, String path, String content) {
        return LlmPromptMessage.assistantToolCalls(null, List.of(LlmToolCall.builder()
                .toolCallId(id)
                .toolName("project_write_file")
                .argumentsJson(writeJson(java.util.Map.of("filePath", path, "content", content)))
                .build()));
    }

    private LlmPromptMessage writeResult(String id, String path, String summary) {
        return LlmPromptMessage.toolResult(LlmToolResult.builder()
                .toolCallId(id)
                .toolName("project_write_file")
                .text(writeJson(java.util.Map.of("status", "success", "summary", summary, "filePath", path)))
                .build());
    }

    private LlmPromptMessage readResult(String id, String path, String content) {
        return LlmPromptMessage.toolResult(LlmToolResult.builder()
                .toolCallId(id)
                .toolName("project_read_file")
                .text(writeJson(java.util.Map.of(
                        "status", "success",
                        "summary", "Read " + path,
                        "filePath", path,
                        "content", content,
                        "bytes", content.length(),
                        "lines", 1,
                        "sha256", "hash-" + id)))
                .build());
    }

    private LlmPromptMessage commandResult(String id, String stdout, String stderr) {
        return LlmPromptMessage.toolResult(LlmToolResult.builder()
                .toolCallId(id)
                .toolName("project_run_command")
                .error(true)
                .text(writeJson(java.util.Map.of(
                        "status", "error",
                        "summary", "Command failed",
                        "command", "npm test",
                        "stdout", stdout,
                        "stderr", stderr,
                        "exitCode", 1,
                        "effectiveCwd", "/workspace")))
                .build());
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new AssertionError(ex);
        }
    }

    private JsonNode readJson(String text) {
        try {
            return objectMapper.readTree(text);
        } catch (Exception ex) {
            throw new AssertionError(ex);
        }
    }
}
