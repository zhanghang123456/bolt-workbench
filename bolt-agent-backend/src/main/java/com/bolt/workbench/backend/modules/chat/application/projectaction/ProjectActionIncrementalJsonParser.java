package com.bolt.workbench.backend.modules.chat.application.projectaction;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * ProjectAction native tool arguments 的增量 JSON 解析器。
 * 只暴露已完成的安全字符串字段与 content 增量，避免把 raw argumentsDelta 透给前端。
 */
@Component
@RequiredArgsConstructor
public class ProjectActionIncrementalJsonParser {

    private final ObjectMapper objectMapper;

    /**
     * 当 arguments 已经是完整 JSON object 时解析完整对象；不完整或非对象统一返回 null。
     */
    public JsonNode tryParseObject(String argumentsJson) {
        if (argumentsJson == null || argumentsJson.isBlank()) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(argumentsJson);
            return node != null && node.isObject() ? node : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * 读取已完整出现的字符串字段；JSON 尚未闭合时也能提取 schemaVersion/filePath/operation 等元数据。
     */
    public String readStringField(String argumentsJson, String fieldName) {
        if (argumentsJson == null || fieldName == null || fieldName.isBlank()) {
            return null;
        }
        JsonNode parsed = tryParseObject(argumentsJson);
        if (parsed != null) {
            JsonNode value = parsed.get(fieldName);
            return value != null && value.isTextual() ? value.asText() : null;
        }
        ParsedString parsedString = readRawStringField(argumentsJson, fieldName);
        return parsedString != null && parsedString.complete() ? parsedString.value() : null;
    }

    /**
     * 读取 content 字段目前已经安全解码出的前缀，遇到未完成转义序列时自动停在安全边界。
     */
    public String readContentPrefix(String argumentsJson) {
        ParsedString parsedString = readRawStringField(argumentsJson, "content");
        return parsedString == null ? null : parsedString.value();
    }

    private ParsedString readRawStringField(String json, String fieldName) {
        String marker = "\"" + fieldName + "\"";
        int markerIndex = json.indexOf(marker);
        if (markerIndex < 0) {
            return null;
        }
        int colon = json.indexOf(':', markerIndex + marker.length());
        if (colon < 0) {
            return null;
        }
        int cursor = colon + 1;
        while (cursor < json.length() && Character.isWhitespace(json.charAt(cursor))) {
            cursor++;
        }
        if (cursor >= json.length() || json.charAt(cursor) != '"') {
            return null;
        }
        return decodeJsonStringPrefix(json, cursor + 1);
    }

    private ParsedString decodeJsonStringPrefix(String json, int start) {
        StringBuilder builder = new StringBuilder();
        int cursor = start;
        while (cursor < json.length()) {
            char ch = json.charAt(cursor++);
            if (ch == '"') {
                return new ParsedString(builder.toString(), true);
            }
            if (ch != '\\') {
                builder.append(ch);
                continue;
            }
            if (cursor >= json.length()) {
                break;
            }
            char escaped = json.charAt(cursor++);
            switch (escaped) {
                case '"' -> builder.append('"');
                case '\\' -> builder.append('\\');
                case '/' -> builder.append('/');
                case 'b' -> builder.append('\b');
                case 'f' -> builder.append('\f');
                case 'n' -> builder.append('\n');
                case 'r' -> builder.append('\r');
                case 't' -> builder.append('\t');
                case 'u' -> {
                    if (cursor + 4 > json.length()) {
                        return new ParsedString(builder.toString(), false);
                    }
                    String hex = json.substring(cursor, cursor + 4);
                    if (!hex.matches("[0-9a-fA-F]{4}")) {
                        return new ParsedString(builder.toString(), false);
                    }
                    builder.append((char) Integer.parseInt(hex, 16));
                    cursor += 4;
                }
                default -> {
                    return new ParsedString(builder.toString(), false);
                }
            }
        }
        return new ParsedString(builder.toString(), false);
    }

    private record ParsedString(String value, boolean complete) {
    }
}
