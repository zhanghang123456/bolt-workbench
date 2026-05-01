package com.bolt.workbench.backend.modules.context.contract.parser;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 复刻旧用户消息中的 model/provider marker 清洗行为，但不参与最终模型选择决策。
 */
@Component
public class LegacyModelProviderMessageParser {

    private static final Pattern MODEL_PATTERN = Pattern.compile("^\\[Model: (.*?)\\]\\n\\n");
    private static final Pattern PROVIDER_PATTERN = Pattern.compile("\\[Provider: (.*?)\\]\\n\\n");

    /**
     * 对字符串或多模态数组执行旧 marker 清洗，保留非 text 项供后续链路继续使用。
     */
    public Object removeLegacyMarkers(Object content) {
        if (content instanceof String textContent) {
            return cleanText(textContent);
        }
        if (content instanceof List<?> multiPartContent) {
            return sanitizeMultiPartContent(multiPartContent);
        }
        return content;
    }

    private List<Object> sanitizeMultiPartContent(List<?> multiPartContent) {
        List<Object> sanitized = new ArrayList<>(multiPartContent.size());
        for (Object item : multiPartContent) {
            if (item instanceof Map<?, ?> rawMap && "text".equals(rawMap.get("type"))) {
                Map<String, Object> clonedMap = new LinkedHashMap<>();
                rawMap.forEach((key, value) -> clonedMap.put(String.valueOf(key), value));
                Object text = clonedMap.get("text");
                clonedMap.put("text", text instanceof String textValue ? cleanText(textValue) : text);
                sanitized.add(clonedMap);
                continue;
            }
            sanitized.add(item);
        }
        return sanitized;
    }

    private String cleanText(String textContent) {
        return PROVIDER_PATTERN.matcher(MODEL_PATTERN.matcher(textContent).replaceFirst("")).replaceFirst("");
    }
}
