package com.bolt.workbench.backend.modules.chat.infrastructure.projectaction;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 宽容型 legacy boltArtifact / boltAction 解析器：
 * - 接受任意文本，仅提取 <boltArtifact> 与 <boltAction> 块，其余内容忽略。
 * - 未闭合的标签不报错，仅标记 complete=false，由下游决定是否交付。
 * - 本类不做路径 / 命令校验，哪怕是明显非法的动作也会原样返回，交 normalizer + validator 判决。
 */
@Component
public class LegacyBoltArtifactParser {

    // 使用 \b 边界避免误匹配 <boltArtifactX>；同时容忍其他字母大小写。
    private static final Pattern ARTIFACT_OPEN = Pattern.compile(
            "<boltArtifact\\b([^>]*)>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ARTIFACT_CLOSE = Pattern.compile(
            "</boltArtifact\\s*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ACTION_OPEN = Pattern.compile(
            "<boltAction\\b([^>]*)>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ACTION_CLOSE = Pattern.compile(
            "</boltAction\\s*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTRIBUTE = Pattern.compile(
            "([A-Za-z_][\\w.-]*)\\s*=\\s*\"([^\"]*)\"");

    /**
     * 解析完整的文本块为 artifact 列表。连续多个 artifact 按顺序返回。
     */
    public List<ParsedBoltArtifact> parse(String text) {
        List<ParsedBoltArtifact> artifacts = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return artifacts;
        }
        int cursor = 0;
        Matcher artOpen = ARTIFACT_OPEN.matcher(text);
        while (artOpen.find(cursor)) {
            Map<String, String> attrs = parseAttributes(artOpen.group(1));
            int innerStart = artOpen.end();
            Matcher artClose = ARTIFACT_CLOSE.matcher(text);
            boolean complete;
            int innerEnd;
            int nextCursor;
            if (artClose.find(innerStart)) {
                innerEnd = artClose.start();
                nextCursor = artClose.end();
                complete = true;
            } else {
                innerEnd = text.length();
                nextCursor = text.length();
                complete = false;
            }
            String inner = text.substring(innerStart, innerEnd);
            List<ParsedBoltAction> actions = parseActions(inner);
            artifacts.add(ParsedBoltArtifact.builder()
                    .artifactId(attrs.get("id"))
                    .title(attrs.get("title"))
                    .actions(actions)
                    .complete(complete)
                    .build());
            if (!complete) {
                break;
            }
            cursor = nextCursor;
        }
        return artifacts;
    }

    private List<ParsedBoltAction> parseActions(String inner) {
        List<ParsedBoltAction> actions = new ArrayList<>();
        if (inner == null || inner.isEmpty()) {
            return actions;
        }
        int cursor = 0;
        Matcher open = ACTION_OPEN.matcher(inner);
        while (open.find(cursor)) {
            Map<String, String> attrs = parseAttributes(open.group(1));
            int contentStart = open.end();
            Matcher close = ACTION_CLOSE.matcher(inner);
            boolean complete;
            int contentEnd;
            int nextCursor;
            if (close.find(contentStart)) {
                contentEnd = close.start();
                nextCursor = close.end();
                complete = true;
            } else {
                contentEnd = inner.length();
                nextCursor = inner.length();
                complete = false;
            }
            String content = inner.substring(contentStart, contentEnd);
            actions.add(ParsedBoltAction.builder()
                    .type(attrs.get("type"))
                    .attributes(attrs)
                    .content(content)
                    .complete(complete)
                    .build());
            if (!complete) {
                break;
            }
            cursor = nextCursor;
        }
        return actions;
    }

    /**
     * 提取 key="value" 形式的属性。键名一律转小写，避免下游重复判断大小写。
     */
    private Map<String, String> parseAttributes(String raw) {
        Map<String, String> map = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) {
            return map;
        }
        Matcher m = ATTRIBUTE.matcher(raw);
        while (m.find()) {
            map.put(m.group(1).toLowerCase(Locale.ROOT), m.group(2));
        }
        return map;
    }
}
