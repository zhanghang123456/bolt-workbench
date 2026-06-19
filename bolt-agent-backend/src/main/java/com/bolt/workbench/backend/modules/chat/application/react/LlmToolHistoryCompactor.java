package com.bolt.workbench.backend.modules.chat.application.react;

import com.bolt.workbench.backend.modules.chat.application.react.context.ToolHistoryCompactionOptions;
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
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class LlmToolHistoryCompactor {

    private static final String PROJECT_WRITE_FILE = "project_write_file";
    private static final String PROJECT_READ_FILE = "project_read_file";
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

    public LlmPrompt compact(LlmPrompt prompt, ToolHistoryCompactionOptions options) {
        if (prompt == null || prompt.getMessages() == null || prompt.getMessages().isEmpty()) {
            return prompt;
        }
        ToolHistoryCompactionOptions normalized = normalize(options);
        int recentToolBlockStart = recentToolBlockStart(prompt.getMessages(), normalized.keepRecentToolSteps());
        List<LlmPromptMessage> sanitizedMessages = sanitizeMessages(prompt.getMessages(), recentToolBlockStart, normalized);
        List<LlmPromptMessage> foldedMessages = foldEarlierToolHistory(sanitizedMessages, recentToolBlockStart);
        return new LlmPrompt(prompt.getSystem(), foldedMessages);
    }

    private ToolHistoryCompactionOptions normalize(ToolHistoryCompactionOptions options) {
        if (options == null) {
            return new ToolHistoryCompactionOptions(3, 131072);
        }
        return options;
    }

    private List<LlmPromptMessage> sanitizeMessages(
            List<LlmPromptMessage> messages,
            int recentToolBlockStart,
            ToolHistoryCompactionOptions options) {
        List<LlmPromptMessage> sanitized = new ArrayList<>();
        for (int index = 0; index < messages.size(); index++) {
            LlmPromptMessage message = messages.get(index);
            boolean recentStep = recentToolBlockStart >= 0 && index >= recentToolBlockStart;
            sanitized.add(sanitizeMessage(message, recentStep, options));
        }
        return sanitized;
    }

    private LlmPromptMessage sanitizeMessage(
            LlmPromptMessage message,
            boolean recentStep,
            ToolHistoryCompactionOptions options) {
        if (message == null) {
            return null;
        }
        if (message.getRole() == LlmPromptRole.ASSISTANT && hasToolCalls(message.getToolCalls())) {
            return LlmPromptMessage.assistantToolCalls(
                    message.getContent(),
                    message.getToolCalls().stream()
                            .map(toolCall -> sanitizeToolCall(toolCall, recentStep, options))
                            .toList());
        }
        if (message.getRole() == LlmPromptRole.TOOL && message.getToolResult() != null) {
            return LlmPromptMessage.toolResult(sanitizeToolResult(message.getToolResult(), recentStep, options));
        }
        return message;
    }

    private LlmToolCall sanitizeToolCall(
            LlmToolCall toolCall,
            boolean recentStep,
            ToolHistoryCompactionOptions options) {
        if (toolCall == null) {
            return null;
        }
        return LlmToolCall.builder()
                .toolCallId(toolCall.getToolCallId())
                .toolCallIndex(toolCall.getToolCallIndex())
                .toolName(toolCall.getToolName())
                .argumentsJson(sanitizeArguments(toolCall.getToolName(), toolCall.getArgumentsJson(), recentStep, options))
                .build();
    }

    private String sanitizeArguments(
            String toolName,
            String argumentsJson,
            boolean recentStep,
            ToolHistoryCompactionOptions options) {
        if (argumentsJson == null || argumentsJson.isBlank()) {
            return argumentsJson;
        }
        try {
            JsonNode root = objectMapper.readTree(argumentsJson);
            JsonNode sanitized = sanitizeArgumentsNode(toolName, root, recentStep, options);
            return objectMapper.writeValueAsString(sanitized);
        } catch (JsonProcessingException ex) {
            return fallbackSanitizeText(argumentsJson, options.recentToolArgsMaxBytes());
        }
    }

    private JsonNode sanitizeArgumentsNode(
            String toolName,
            JsonNode root,
            boolean recentStep,
            ToolHistoryCompactionOptions options) {
        if (PROJECT_WRITE_FILE.equals(toolName) && root != null && root.isObject()) {
            return sanitizeFileContentNode((ObjectNode) root, CONTENT, recentStep, options, "wrote file content");
        }
        if (PROJECT_RUN_COMMAND.equals(toolName)) {
            return sanitizeUnknownNode(root, options.recentToolArgsMaxBytes());
        }
        return sanitizeUnknownNode(root, options.recentToolArgsMaxBytes());
    }

    private LlmToolResult sanitizeToolResult(
            LlmToolResult toolResult,
            boolean recentStep,
            ToolHistoryCompactionOptions options) {
        if (toolResult == null) {
            return null;
        }
        return LlmToolResult.builder()
                .toolCallId(toolResult.getToolCallId())
                .toolName(toolResult.getToolName())
                .text(sanitizeToolResultText(toolResult, recentStep, options))
                .error(toolResult.getError())
                .build();
    }

    private String sanitizeToolResultText(
            LlmToolResult toolResult,
            boolean recentStep,
            ToolHistoryCompactionOptions options) {
        String text = toolResult.getText();
        if (text == null || text.isBlank()) {
            return text;
        }
        try {
            JsonNode root = objectMapper.readTree(text);
            JsonNode sanitized = sanitizeToolResultNode(toolResult.getToolName(), root, recentStep, options);
            return objectMapper.writeValueAsString(sanitized);
        } catch (JsonProcessingException ex) {
            return fallbackSanitizeText(text, options.recentToolArgsMaxBytes());
        }
    }

    private JsonNode sanitizeToolResultNode(
            String toolName,
            JsonNode root,
            boolean recentStep,
            ToolHistoryCompactionOptions options) {
        if (PROJECT_RUN_COMMAND.equals(toolName) && root != null && root.isObject()) {
            return sanitizeRunCommandResult((ObjectNode) root, options.recentToolArgsMaxBytes());
        }
        if (PROJECT_WRITE_FILE.equals(toolName) && root != null && root.isObject()) {
            return sanitizeWriteFileResult((ObjectNode) root);
        }
        if (PROJECT_READ_FILE.equals(toolName) && root != null && root.isObject()) {
            return sanitizeReadFileResult((ObjectNode) root, recentStep, options);
        }
        return sanitizeUnknownNode(root, options.recentToolArgsMaxBytes());
    }

    private ObjectNode sanitizeWriteFileResult(ObjectNode root) {
        ObjectNode sanitized = objectMapper.createObjectNode();
        copyIfPresent(root, sanitized, "toolCallId");
        copyIfPresent(root, sanitized, "toolName");
        copyIfPresent(root, sanitized, "status");
        copyIfPresent(root, sanitized, "summary");
        copyIfPresent(root, sanitized, "filePath");
        copyIfPresent(root, sanitized, "writtenFiles");
        copyIfPresent(root, sanitized, "bytes");
        copyIfPresent(root, sanitized, "lines");
        copyIfPresent(root, sanitized, "sha256");
        copyIfPresent(root, sanitized, "truncated");
        copyIfPresent(root, sanitized, "errorCode");
        copyIfPresent(root, sanitized, "errorMessage");
        return sanitized;
    }

    private ObjectNode sanitizeReadFileResult(
            ObjectNode root,
            boolean recentStep,
            ToolHistoryCompactionOptions options) {
        ObjectNode sanitized = objectMapper.createObjectNode();
        copyIfPresent(root, sanitized, "toolCallId");
        copyIfPresent(root, sanitized, "toolName");
        copyIfPresent(root, sanitized, "status");
        copyIfPresent(root, sanitized, "summary");
        copyIfPresent(root, sanitized, "filePath");
        copyIfPresent(root, sanitized, "bytes");
        copyIfPresent(root, sanitized, "lines");
        copyIfPresent(root, sanitized, "sha256");
        copyIfPresent(root, sanitized, "errorCode");
        copyIfPresent(root, sanitized, "errorMessage");
        String content = textField(root, CONTENT);
        if (content != null) {
            appendContentSummary(
                    sanitized,
                    content,
                    recentStep && utf8Length(content) <= options.recentToolArgsMaxBytes(),
                    recentStep,
                    "read file content");
        }
        return sanitized;
    }

    private ObjectNode sanitizeRunCommandResult(ObjectNode root, int byteBudget) {
        ObjectNode sanitized = objectMapper.createObjectNode();
        copyIfPresent(root, sanitized, "toolCallId");
        copyIfPresent(root, sanitized, "toolName");
        copyIfPresent(root, sanitized, "status");
        copyIfPresent(root, sanitized, "summary");
        copyIfPresent(root, sanitized, "command");
        copyIfPresent(root, sanitized, "exitCode");
        copyIfPresent(root, sanitized, "errorCode");
        copyIfPresent(root, sanitized, "errorMessage");
        copyIfPresent(root, sanitized, "effectiveCwd");

        String stdout = textField(root, "stdout", "stdoutPreview", "stdoutTail");
        String stderr = textField(root, "stderr", "stderrPreview", "stderrTail");
        appendBudgetedText(sanitized, "stdout", stdout, byteBudget);
        appendBudgetedText(sanitized, "stderr", stderr, byteBudget);

        List<String> diagnostics = extractDiagnostics(stdout, stderr);
        if (!diagnostics.isEmpty()) {
            ArrayNode diagnosticsNode = sanitized.putArray("diagnostics");
            diagnostics.forEach(diagnosticsNode::add);
        }
        boolean truncated = booleanField(root, "truncated")
                || isOverBudget(stdout, byteBudget)
                || isOverBudget(stderr, byteBudget);
        sanitized.put("truncated", truncated);
        if (truncated && (sanitized.get("summary") == null || sanitized.get("summary").isNull())) {
            sanitized.put("summary", "Command output summarized and truncated for model-facing history.");
        }
        return sanitized;
    }

    private ObjectNode sanitizeFileContentNode(
            ObjectNode root,
            String contentField,
            boolean recentStep,
            ToolHistoryCompactionOptions options,
            String summaryPrefix) {
        ObjectNode sanitized = objectMapper.createObjectNode();
        root.fields().forEachRemaining(entry -> {
            if (!contentField.equals(entry.getKey())) {
                sanitized.set(entry.getKey(), sanitizeUnknownNode(entry.getValue(), options.recentToolArgsMaxBytes()));
            }
        });
        String content = textField(root, contentField);
        if (content != null) {
            appendContentSummary(
                    sanitized,
                    content,
                    recentStep && utf8Length(content) <= options.recentToolArgsMaxBytes(),
                    recentStep,
                    summaryPrefix);
        }
        return sanitized;
    }

    private void appendContentSummary(
            ObjectNode sanitized,
            String content,
            boolean keepFullContent,
            boolean keepHeadTail,
            String summaryPrefix) {
        if (keepFullContent) {
            sanitized.put(CONTENT, content);
            return;
        }
        sanitized.put("contentSummary", summaryPrefix + " summarized");
        sanitized.put("contentBytes", utf8Length(content));
        sanitized.put("contentLines", countLines(content));
        sanitized.put("contentHash", "sha256:" + sha256(content));
        if (keepHeadTail) {
            sanitized.put("contentHead", head(content));
            sanitized.put("contentTail", tail(content));
        }
    }

    private JsonNode sanitizeUnknownNode(JsonNode root, int byteBudget) {
        if (root == null || root.isNull()) {
            return NullNode.instance;
        }
        if (root.isTextual()) {
            String value = root.asText();
            if (!isOverBudget(value, byteBudget)) {
                return TextNode.valueOf(value);
            }
            ObjectNode summary = objectMapper.createObjectNode();
            summary.put("summary", "text field truncated");
            summary.put("head", head(value));
            summary.put("tail", tail(value));
            summary.put("omittedChars", Math.max(0, value.length() - head(value).length() - tail(value).length()));
            summary.put("originalChars", value.length());
            return summary;
        }
        if (root.isObject()) {
            ObjectNode copy = objectMapper.createObjectNode();
            root.fields().forEachRemaining(entry -> copy.set(entry.getKey(), sanitizeUnknownNode(entry.getValue(), byteBudget)));
            return copy;
        }
        if (root.isArray()) {
            ArrayNode copy = objectMapper.createArrayNode();
            for (JsonNode item : root) {
                copy.add(sanitizeUnknownNode(item, byteBudget));
            }
            return copy;
        }
        if (root.isBoolean()) {
            return BooleanNode.valueOf(root.booleanValue());
        }
        return root.deepCopy();
    }

    private void appendBudgetedText(ObjectNode target, String fieldPrefix, String value, int byteBudget) {
        if (value == null) {
            return;
        }
        if (!isOverBudget(value, byteBudget)) {
            target.put(fieldPrefix, value);
            return;
        }
        String head = head(value);
        String tail = tail(value);
        target.put(fieldPrefix + "Head", head);
        target.put(fieldPrefix + "Tail", tail);
        target.put(fieldPrefix + "OmittedChars", Math.max(0, value.length() - head.length() - tail.length()));
        target.put(fieldPrefix + "OmittedLines", countLines(middle(value, head.length(), tail.length())));
    }

    private List<String> extractDiagnostics(String stdout, String stderr) {
        List<String> diagnostics = new ArrayList<>();
        diagnostics.addAll(extractKeywordLines(stderr));
        diagnostics.addAll(extractKeywordLines(stdout));
        if (diagnostics.isEmpty()) {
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

    private List<LlmPromptMessage> foldEarlierToolHistory(List<LlmPromptMessage> messages, int recentToolBlockStart) {
        if (recentToolBlockStart <= 0) {
            return messages;
        }
        List<ToolActivity> activities = collectToolActivities(messages.subList(0, recentToolBlockStart));
        if (activities.isEmpty()) {
            return messages;
        }
        List<LlmPromptMessage> folded = new ArrayList<>();
        for (int index = 0; index < recentToolBlockStart; index++) {
            LlmPromptMessage message = messages.get(index);
            if (!isToolHistoryMessage(message)) {
                folded.add(message);
            }
        }
        folded.add(LlmPromptMessage.text(LlmPromptRole.ASSISTANT, buildEarlierToolSummary(activities)));
        folded.addAll(messages.subList(recentToolBlockStart, messages.size()));
        return folded;
    }

    private int recentToolBlockStart(List<LlmPromptMessage> messages, int keepRecentToolSteps) {
        List<Integer> starts = toolBlockStarts(messages);
        if (starts.isEmpty()) {
            return -1;
        }
        return starts.get(Math.max(0, starts.size() - Math.max(1, keepRecentToolSteps)));
    }

    private List<Integer> toolBlockStarts(List<LlmPromptMessage> messages) {
        List<Integer> starts = new ArrayList<>();
        for (int index = 0; index < messages.size(); index++) {
            LlmPromptMessage message = messages.get(index);
            if (message == null) {
                continue;
            }
            if (message.getRole() == LlmPromptRole.ASSISTANT && hasToolCalls(message.getToolCalls())) {
                starts.add(index);
                continue;
            }
            if (message.getRole() == LlmPromptRole.TOOL
                    && message.getToolResult() != null
                    && (index == 0
                    || messages.get(index - 1) == null
                    || messages.get(index - 1).getRole() != LlmPromptRole.ASSISTANT
                    || !hasToolCalls(messages.get(index - 1).getToolCalls()))) {
                starts.add(index);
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
        if (PROJECT_READ_FILE.equals(activity.toolName)) {
            return activity.toolName + " " + activity.toolCallId + " " + status + ": " + readFileSummary(activity);
        }
        if (PROJECT_RUN_COMMAND.equals(activity.toolName)) {
            return activity.toolName + " " + activity.toolCallId + " " + status + ": " + commandSummary(activity);
        }
        return firstNonBlank(activity.toolName, "unknown_tool")
                + " "
                + activity.toolCallId
                + " "
                + status
                + ": "
                + genericResultSummary(activity.resultText);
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

    private String readFileSummary(ToolActivity activity) {
        String path = jsonText(activity.resultText, "filePath");
        String lines = jsonText(activity.resultText, "lines", "contentLines");
        String bytes = jsonText(activity.resultText, "bytes", "contentBytes");
        String resultSummary = jsonText(activity.resultText, "summary", "contentSummary");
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
        return builder.isEmpty() ? "read-file activity summarized" : builder.toString();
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
            target.set(fieldName, value.deepCopy());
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

    private String fallbackSanitizeText(String text, int byteBudget) {
        if (text == null || !isOverBudget(text, byteBudget)) {
            return text;
        }
        ObjectNode node = objectMapper.createObjectNode();
        node.put("summary", "non-JSON text truncated");
        node.put("head", head(text));
        node.put("tail", tail(text));
        node.put("omittedChars", Math.max(0, text.length() - head(text).length() - tail(text).length()));
        try {
            return objectMapper.writeValueAsString(node);
        } catch (JsonProcessingException ignored) {
            return text.substring(0, Math.min(text.length(), 1024));
        }
    }

    private boolean isOverBudget(String value, int byteBudget) {
        return value != null && utf8Length(value) > byteBudget;
    }

    private int utf8Length(String value) {
        return value == null ? 0 : value.getBytes(StandardCharsets.UTF_8).length;
    }

    private String head(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        int length = Math.max(1, Math.min(value.length(), 256));
        return value.substring(0, length);
    }

    private String tail(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        int length = Math.max(1, Math.min(value.length(), 256));
        return value.substring(value.length() - length);
    }

    private String middle(String value, int headLength, int tailLength) {
        if (value == null || value.length() <= headLength + tailLength) {
            return "";
        }
        return value.substring(headLength, value.length() - tailLength);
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
