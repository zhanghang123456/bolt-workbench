package com.bolt.workbench.backend.modules.chat.application.react;

import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptMessage;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptRole;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolCall;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolResult;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.BooleanNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Builds model-facing tool history while preserving raw chat/run records elsewhere.
 */
@Component
@RequiredArgsConstructor
public class LlmToolHistoryCompactor {

    private static final String PROJECT_WRITE_FILE = "project_write_file";
    private static final String PROJECT_RUN_COMMAND = "project_run_command";
    private static final String CONTENT = "content";
    private static final List<String> DIAGNOSTIC_KEYWORDS = List.of(
            "error",
            "failed",
            "failure",
            "exception",
            "cannot",
            "not found",
            "permission denied",
            "timeout",
            "syntax",
            "compile",
            "test",
            "assert");

    private final ObjectMapper objectMapper;

    @Value("${bolt.chat.react.prompt-compaction.enabled:true}")
    private boolean enabled;

    @Value("${bolt.chat.react.prompt-compaction.max-tool-result-chars:4000}")
    private int maxToolResultChars;

    @Value("${bolt.chat.react.prompt-compaction.max-command-stdout-chars:4000}")
    private int maxCommandStdoutChars;

    @Value("${bolt.chat.react.prompt-compaction.max-command-stderr-chars:4000}")
    private int maxCommandStderrChars;

    @Value("${bolt.chat.react.prompt-compaction.max-unknown-tool-field-chars:2000}")
    private int maxUnknownToolFieldChars;

    @Value("${bolt.chat.react.prompt-compaction.recent-tool-blocks-to-preserve:1}")
    private int recentToolBlocksToPreserve;

    public LlmPrompt compact(LlmPrompt prompt) {
        if (!enabled || prompt == null || prompt.getMessages() == null || prompt.getMessages().isEmpty()) {
            return prompt;
        }
        int recentToolBlockStart = recentToolBlockStart(prompt.getMessages());
        List<LlmPromptMessage> sanitizedMessages = sanitizeMessages(prompt.getMessages(), recentToolBlockStart);
        List<LlmPromptMessage> foldedMessages = foldEarlierToolHistory(sanitizedMessages);
        return new LlmPrompt(prompt.getSystem(), foldedMessages);
    }

    private List<LlmPromptMessage> sanitizeMessages(List<LlmPromptMessage> messages, int recentToolBlockStart) {
        List<LlmPromptMessage> sanitized = new ArrayList<>();
        for (int index = 0; index < messages.size(); index++) {
            LlmPromptMessage message = messages.get(index);
            sanitized.add(sanitizeMessage(message, recentToolBlockStart >= 0 && index >= recentToolBlockStart));
        }
        return sanitized;
    }

    private LlmPromptMessage sanitizeMessage(LlmPromptMessage message) {
        return sanitizeMessage(message, false);
    }

    private LlmPromptMessage sanitizeMessage(LlmPromptMessage message, boolean preserveRawContent) {
        if (message == null) {
            return null;
        }
        if (message.getRole() == LlmPromptRole.ASSISTANT && hasToolCalls(message.getToolCalls())) {
            return LlmPromptMessage.assistantToolCalls(
                    message.getContent(),
                    message.getToolCalls().stream()
                            .map(toolCall -> sanitizeToolCall(toolCall, preserveRawContent))
                            .toList());
        }
        if (message.getRole() == LlmPromptRole.TOOL && message.getToolResult() != null) {
            return LlmPromptMessage.toolResult(sanitizeToolResult(message.getToolResult(), preserveRawContent));
        }
        return message;
    }

    private LlmToolCall sanitizeToolCall(LlmToolCall toolCall, boolean preserveRawContent) {
        if (toolCall == null) {
            return null;
        }
        return LlmToolCall.builder()
                .toolCallId(toolCall.getToolCallId())
                .toolCallIndex(toolCall.getToolCallIndex())
                .toolName(toolCall.getToolName())
                .argumentsJson(sanitizeArguments(toolCall.getToolName(), toolCall.getArgumentsJson(), preserveRawContent))
                .build();
    }

    private String sanitizeArguments(String toolName, String argumentsJson, boolean preserveRawContent) {
        if (argumentsJson == null || argumentsJson.isBlank()) {
            return argumentsJson;
        }
        try {
            JsonNode root = objectMapper.readTree(argumentsJson);
            JsonNode sanitized = sanitizeArgumentsNode(toolName, root, preserveRawContent);
            return objectMapper.writeValueAsString(sanitized);
        } catch (JsonProcessingException ex) {
            return fallbackSanitizeText(argumentsJson, maxUnknownToolFieldChars);
        }
    }

    private JsonNode sanitizeArgumentsNode(String toolName, JsonNode root, boolean preserveRawContent) {
        if (PROJECT_WRITE_FILE.equals(toolName) && root != null && root.isObject()) {
            return preserveRawContent ? root.deepCopy() : sanitizeWriteFileArguments((ObjectNode) root);
        }
        if (PROJECT_RUN_COMMAND.equals(toolName)) {
            return sanitizeRunCommandArguments(root);
        }
        return sanitizeUnknownNode(root);
    }

    private ObjectNode sanitizeWriteFileArguments(ObjectNode root) {
        ObjectNode sanitized = JsonNodeFactory.instance.objectNode();
        root.fields().forEachRemaining(entry -> {
            String fieldName = entry.getKey();
            JsonNode value = entry.getValue();
            if (!CONTENT.equals(fieldName)) {
                sanitized.set(fieldName, sanitizeUnknownNode(value));
            }
        });
        JsonNode contentNode = root.get(CONTENT);
        String content = contentNode == null || contentNode.isNull() ? null : contentNode.asText();
        if (content != null) {
            sanitized.put("contentSummary", "wrote " + countLines(content) + " lines");
            sanitized.put("contentBytes", content.getBytes(StandardCharsets.UTF_8).length);
            sanitized.put("contentLines", countLines(content));
            sanitized.put("contentHash", "sha256:" + sha256(content));
        }
        return sanitized;
    }

    private JsonNode sanitizeRunCommandArguments(JsonNode root) {
        return sanitizeLongTextFields(root, maxUnknownToolFieldChars);
    }

    private JsonNode sanitizeUnknownNode(JsonNode root) {
        return sanitizeLongTextFields(root, maxUnknownToolFieldChars);
    }

    private JsonNode sanitizeLongTextFields(JsonNode node, int budget) {
        if (node == null || node.isNull()) {
            return NullNode.instance;
        }
        if (node.isTextual()) {
            String value = node.asText();
            if (value.length() <= budget) {
                return TextNode.valueOf(value);
            }
            ObjectNode summary = JsonNodeFactory.instance.objectNode();
            summary.put("summary", "text field truncated");
            summary.put("head", value.substring(0, headBudget(budget)));
            summary.put("tail", value.substring(value.length() - tailBudget(budget)));
            summary.put("omittedChars", value.length() - headBudget(budget) - tailBudget(budget));
            summary.put("originalChars", value.length());
            return summary;
        }
        if (node.isObject()) {
            ObjectNode copy = JsonNodeFactory.instance.objectNode();
            node.fields().forEachRemaining(entry -> copy.set(entry.getKey(), sanitizeLongTextFields(entry.getValue(), budget)));
            return copy;
        }
        if (node.isArray()) {
            ArrayNode copy = JsonNodeFactory.instance.arrayNode();
            for (JsonNode item : node) {
                copy.add(sanitizeLongTextFields(item, budget));
            }
            return copy;
        }
        if (node.isBoolean()) {
            return BooleanNode.valueOf(node.booleanValue());
        }
        return node.deepCopy();
    }

    private LlmToolResult sanitizeToolResult(LlmToolResult toolResult, boolean preserveRawContent) {
        if (toolResult == null) {
            return null;
        }
        return LlmToolResult.builder()
                .toolCallId(toolResult.getToolCallId())
                .toolName(toolResult.getToolName())
                .text(sanitizeToolResultText(toolResult, preserveRawContent))
                .error(toolResult.getError())
                .build();
    }

    private String sanitizeToolResultText(LlmToolResult toolResult, boolean preserveRawContent) {
        String text = toolResult.getText();
        if (text == null || text.isBlank()) {
            return text;
        }
        try {
            JsonNode root = objectMapper.readTree(text);
            JsonNode sanitized = sanitizeToolResultNode(
                    toolResult.getToolName(),
                    root,
                    Boolean.TRUE.equals(toolResult.getError()),
                    preserveRawContent);
            return objectMapper.writeValueAsString(sanitized);
        } catch (JsonProcessingException ex) {
            int budget = PROJECT_RUN_COMMAND.equals(toolResult.getToolName()) ? maxToolResultChars : maxUnknownToolFieldChars;
            return fallbackSanitizeText(text, budget);
        }
    }

    private JsonNode sanitizeToolResultNode(String toolName, JsonNode root, boolean error, boolean preserveRawContent) {
        if (PROJECT_RUN_COMMAND.equals(toolName) && root != null && root.isObject()) {
            return sanitizeRunCommandResult((ObjectNode) root, error);
        }
        if (PROJECT_WRITE_FILE.equals(toolName) && root != null && root.isObject()) {
            return preserveRawContent ? root.deepCopy() : sanitizeWriteFileResult((ObjectNode) root);
        }
        return sanitizeUnknownNode(root);
    }

    private ObjectNode sanitizeWriteFileResult(ObjectNode root) {
        ObjectNode sanitized = JsonNodeFactory.instance.objectNode();
        copyIfPresent(root, sanitized, "toolCallId");
        copyIfPresent(root, sanitized, "toolName");
        copyIfPresent(root, sanitized, "status");
        copyIfPresent(root, sanitized, "summary");
        copyIfPresent(root, sanitized, "writtenFiles");
        copyIfPresent(root, sanitized, "truncated");
        copyIfPresent(root, sanitized, "errorCode");
        copyIfPresent(root, sanitized, "errorMessage");
        return sanitized;
    }

    private ObjectNode sanitizeRunCommandResult(ObjectNode root, boolean error) {
        ObjectNode sanitized = JsonNodeFactory.instance.objectNode();
        copyIfPresent(root, sanitized, "toolCallId");
        copyIfPresent(root, sanitized, "toolName");
        copyIfPresent(root, sanitized, "status");
        copyIfPresent(root, sanitized, "summary");
        copyIfPresent(root, sanitized, "exitCode");
        copyIfPresent(root, sanitized, "errorCode");
        copyIfPresent(root, sanitized, "errorMessage");
        copyIfPresent(root, sanitized, "effectiveCwd");

        String stdout = textField(root, "stdoutPreview", "stdout");
        String stderr = textField(root, "stderrPreview", "stderr");
        appendBudgetedText(sanitized, "stdout", stdout, maxCommandStdoutChars);
        appendBudgetedText(sanitized, "stderr", stderr, maxCommandStderrChars);

        List<String> diagnostics = extractDiagnostics(stdout, stderr, error);
        if (!diagnostics.isEmpty()) {
            ArrayNode diagnosticsNode = sanitized.putArray("diagnostics");
            diagnostics.forEach(diagnosticsNode::add);
        }
        boolean truncated = booleanField(root, "truncated")
                || isOverBudget(stdout, maxCommandStdoutChars)
                || isOverBudget(stderr, maxCommandStderrChars);
        sanitized.put("truncated", truncated);
        if (truncated) {
            sanitized.put("summary", firstNonBlank(
                    textField(root, "summary"),
                    "Command output summarized and truncated for model-facing history."));
        }
        return sanitized;
    }

    private void appendBudgetedText(ObjectNode target, String fieldPrefix, String value, int budget) {
        if (value == null) {
            return;
        }
        if (value.length() <= budget) {
            target.put(fieldPrefix, value);
            return;
        }
        int head = headBudget(budget);
        int tail = tailBudget(budget);
        target.put(fieldPrefix + "Head", value.substring(0, head));
        target.put(fieldPrefix + "Tail", value.substring(value.length() - tail));
        target.put(fieldPrefix + "OmittedChars", value.length() - head - tail);
        target.put(fieldPrefix + "OmittedLines", countLines(value.substring(head, value.length() - tail)));
    }

    private List<String> extractDiagnostics(String stdout, String stderr, boolean error) {
        List<String> diagnostics = new ArrayList<>();
        diagnostics.addAll(extractKeywordLines(stderr));
        diagnostics.addAll(extractKeywordLines(stdout));
        if (diagnostics.isEmpty() && error) {
            addIfPresent(diagnostics, tailLines(stderr, 8));
            addIfPresent(diagnostics, tailLines(stdout, 8));
        }
        return dedupeAndLimit(diagnostics, 12);
    }

    private List<String> extractKeywordLines(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String[] lines = text.split("\\R", -1);
        Set<Integer> includedIndexes = new LinkedHashSet<>();
        for (int i = 0; i < lines.length; i++) {
            String lower = lines[i].toLowerCase(Locale.ROOT);
            boolean matched = DIAGNOSTIC_KEYWORDS.stream().anyMatch(lower::contains);
            if (matched) {
                includedIndexes.add(Math.max(0, i - 1));
                includedIndexes.add(i);
                if (i + 1 < lines.length) {
                    includedIndexes.add(i + 1);
                }
            }
        }
        return includedIndexes.stream()
                .map(index -> lines[index])
                .filter(line -> line != null && !line.isBlank())
                .toList();
    }

    private List<String> dedupeAndLimit(List<String> diagnostics, int limit) {
        List<String> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String diagnostic : diagnostics) {
            if (diagnostic == null || diagnostic.isBlank() || !seen.add(diagnostic)) {
                continue;
            }
            result.add(diagnostic);
            if (result.size() >= limit) {
                break;
            }
        }
        return result;
    }

    private List<LlmPromptMessage> foldEarlierToolHistory(List<LlmPromptMessage> messages) {
        int lastToolBlockStart = lastToolBlockStart(messages);
        if (lastToolBlockStart <= 0) {
            return messages;
        }
        List<ToolActivity> activities = collectToolActivities(messages.subList(0, lastToolBlockStart));
        if (activities.isEmpty()) {
            return messages;
        }
        List<LlmPromptMessage> folded = new ArrayList<>();
        for (int index = 0; index < lastToolBlockStart; index++) {
            LlmPromptMessage message = messages.get(index);
            if (!isToolHistoryMessage(message)) {
                folded.add(message);
            }
        }
        folded.add(LlmPromptMessage.text(LlmPromptRole.ASSISTANT, buildEarlierToolSummary(activities)));
        folded.addAll(messages.subList(lastToolBlockStart, messages.size()));
        return folded;
    }

    private int lastToolBlockStart(List<LlmPromptMessage> messages) {
        List<Integer> starts = toolBlockStarts(messages);
        return starts.isEmpty() ? -1 : starts.get(starts.size() - 1);
    }

    private int recentToolBlockStart(List<LlmPromptMessage> messages) {
        List<Integer> starts = toolBlockStarts(messages);
        if (starts.isEmpty()) {
            return -1;
        }
        int preserveCount = Math.max(1, recentToolBlocksToPreserve);
        return starts.get(Math.max(0, starts.size() - preserveCount));
    }

    private List<Integer> toolBlockStarts(List<LlmPromptMessage> messages) {
        List<Integer> starts = new ArrayList<>();
        for (int index = messages.size() - 1; index >= 0; index--) {
            LlmPromptMessage message = messages.get(index);
            if (message != null && message.getRole() == LlmPromptRole.TOOL && message.getToolResult() != null) {
                for (int start = index - 1; start >= 0; start--) {
                    LlmPromptMessage candidate = messages.get(start);
                    if (candidate != null
                            && candidate.getRole() == LlmPromptRole.ASSISTANT
                            && hasToolCalls(candidate.getToolCalls())) {
                        starts.add(0, start);
                        index = start;
                        break;
                    }
                }
                if (starts.isEmpty() || starts.get(0) != index) {
                    starts.add(0, index);
                }
            }
        }
        return starts;
    }

    private List<ToolActivity> collectToolActivities(List<LlmPromptMessage> messages) {
        Map<String, ToolActivity> byId = new LinkedHashMap<>();
        for (LlmPromptMessage message : messages) {
            if (message == null) {
                continue;
            }
            if (message.getRole() == LlmPromptRole.ASSISTANT && hasToolCalls(message.getToolCalls())) {
                for (LlmToolCall toolCall : message.getToolCalls()) {
                    if (toolCall == null) {
                        continue;
                    }
                    String id = firstNonBlank(toolCall.getToolCallId(), "tool-call-" + byId.size());
                    ToolActivity activity = byId.computeIfAbsent(id, ignored -> new ToolActivity(id));
                    activity.toolName = toolCall.getToolName();
                    activity.argumentsJson = toolCall.getArgumentsJson();
                }
            }
            if (message.getRole() == LlmPromptRole.TOOL && message.getToolResult() != null) {
                LlmToolResult result = message.getToolResult();
                String id = firstNonBlank(result.getToolCallId(), "tool-result-" + byId.size());
                ToolActivity activity = byId.computeIfAbsent(id, ignored -> new ToolActivity(id));
                activity.toolName = firstNonBlank(activity.toolName, result.getToolName());
                activity.resultText = result.getText();
                activity.error = Boolean.TRUE.equals(result.getError());
            }
        }
        return byId.values().stream().toList();
    }

    private String buildEarlierToolSummary(List<ToolActivity> activities) {
        StringBuilder builder = new StringBuilder("Earlier tool activity summary:");
        for (ToolActivity activity : activities) {
            builder.append(System.lineSeparator()).append("- ").append(summarizeActivity(activity));
        }
        return builder.toString();
    }

    private String summarizeActivity(ToolActivity activity) {
        String status = activity.resultText == null ? "result missing" : activity.error ? "failed" : statusFromResult(activity.resultText);
        if (PROJECT_WRITE_FILE.equals(activity.toolName)) {
            return activity.toolName + " " + activity.toolCallId + " " + status + ": " + writeFileSummary(activity);
        }
        if (PROJECT_RUN_COMMAND.equals(activity.toolName)) {
            return activity.toolName + " " + activity.toolCallId + " " + status + ": " + commandSummary(activity);
        }
        return firstNonBlank(activity.toolName, "unknown_tool") + " " + activity.toolCallId + " " + status + ": " + genericResultSummary(activity.resultText);
    }

    private String writeFileSummary(ToolActivity activity) {
        String path = jsonText(activity.argumentsJson, "filePath", "path");
        String lines = jsonText(activity.argumentsJson, "contentLines");
        String bytes = jsonText(activity.argumentsJson, "contentBytes");
        String resultSummary = jsonText(activity.resultText, "summary");
        StringBuilder builder = new StringBuilder();
        if (path != null) {
            builder.append("path=").append(path);
        }
        if (lines != null) {
            appendComma(builder).append("lines=").append(lines);
        }
        if (bytes != null) {
            appendComma(builder).append("bytes=").append(bytes);
        }
        if (resultSummary != null) {
            appendComma(builder).append(resultSummary);
        }
        return builder.isEmpty() ? "write-file activity summarized" : builder.toString();
    }

    private String commandSummary(ToolActivity activity) {
        String command = jsonText(activity.argumentsJson, "command");
        String exitCode = jsonText(activity.resultText, "exitCode");
        String resultSummary = jsonText(activity.resultText, "summary");
        String diagnostic = firstDiagnostic(activity.resultText);
        StringBuilder builder = new StringBuilder();
        if (command != null) {
            builder.append("command=`").append(command).append("`");
        }
        if (exitCode != null) {
            appendComma(builder).append("exitCode=").append(exitCode);
        }
        if (resultSummary != null) {
            appendComma(builder).append(resultSummary);
        }
        if (diagnostic != null) {
            appendComma(builder).append("key diagnostic: ").append(diagnostic);
        }
        return builder.isEmpty() ? "command activity summarized" : builder.toString();
    }

    private String genericResultSummary(String resultText) {
        String summary = jsonText(resultText, "summary");
        return summary == null ? "tool activity summarized" : summary;
    }

    private String statusFromResult(String resultText) {
        String status = jsonText(resultText, "status");
        return status == null ? "completed" : status;
    }

    private String firstDiagnostic(String resultText) {
        if (resultText == null) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(resultText);
            JsonNode diagnostics = root.get("diagnostics");
            if (diagnostics != null && diagnostics.isArray() && !diagnostics.isEmpty()) {
                return diagnostics.get(0).asText();
            }
        } catch (JsonProcessingException ignored) {
            return null;
        }
        return null;
    }

    private String jsonText(String json, String... fieldNames) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(json);
            for (String fieldName : fieldNames) {
                JsonNode value = root.get(fieldName);
                if (value != null && !value.isNull()) {
                    return value.isValueNode() ? value.asText() : value.toString();
                }
            }
        } catch (JsonProcessingException ignored) {
            return null;
        }
        return null;
    }

    private boolean isToolHistoryMessage(LlmPromptMessage message) {
        return message != null
                && ((message.getRole() == LlmPromptRole.ASSISTANT && hasToolCalls(message.getToolCalls()))
                || (message.getRole() == LlmPromptRole.TOOL && message.getToolResult() != null));
    }

    private boolean hasToolCalls(List<LlmToolCall> toolCalls) {
        return toolCalls != null && !toolCalls.isEmpty();
    }

    private void copyIfPresent(ObjectNode source, ObjectNode target, String fieldName) {
        JsonNode value = source.get(fieldName);
        if (value != null) {
            target.set(fieldName, sanitizeUnknownNode(value));
        }
    }

    private String textField(ObjectNode root, String... names) {
        for (String name : names) {
            JsonNode value = root.get(name);
            if (value != null && !value.isNull()) {
                return value.asText();
            }
        }
        return null;
    }

    private boolean booleanField(ObjectNode root, String name) {
        JsonNode value = root.get(name);
        return value != null && value.asBoolean(false);
    }

    private String fallbackSanitizeText(String text, int budget) {
        if (text == null || text.length() <= budget) {
            return text;
        }
        int head = headBudget(budget);
        int tail = tailBudget(budget);
        ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("summary", "non-JSON text truncated");
        node.put("head", text.substring(0, head));
        node.put("tail", text.substring(text.length() - tail));
        node.put("omittedChars", text.length() - head - tail);
        try {
            return objectMapper.writeValueAsString(node);
        } catch (JsonProcessingException ignored) {
            return text.substring(0, Math.max(0, budget));
        }
    }

    private int headBudget(int budget) {
        return Math.max(1, Math.max(budget, 2) / 2);
    }

    private int tailBudget(int budget) {
        return Math.max(1, Math.max(budget, 2) - headBudget(budget));
    }

    private boolean isOverBudget(String value, int budget) {
        return value != null && value.length() > budget;
    }

    private int countLines(String value) {
        if (value == null || value.isEmpty()) {
            return 0;
        }
        return value.split("\\R", -1).length;
    }

    private String tailLines(String text, int maxLines) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String[] lines = text.split("\\R", -1);
        int start = Math.max(0, lines.length - maxLines);
        return String.join(System.lineSeparator(), java.util.Arrays.copyOfRange(lines, start, lines.length));
    }

    private void addIfPresent(List<String> target, String value) {
        if (value != null && !value.isBlank()) {
            target.add(value);
        }
    }

    private String firstNonBlank(String first, String second) {
        return first != null && !first.isBlank() ? first : second;
    }

    private StringBuilder appendComma(StringBuilder builder) {
        if (!builder.isEmpty()) {
            builder.append(", ");
        }
        return builder;
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder();
            for (byte next : hash) {
                builder.append(String.format("%02x", next));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
        }
    }

    private static class ToolActivity {
        private final String toolCallId;
        private String toolName;
        private String argumentsJson;
        private String resultText;
        private boolean error;

        private ToolActivity(String toolCallId) {
            this.toolCallId = toolCallId;
        }
    }
}
