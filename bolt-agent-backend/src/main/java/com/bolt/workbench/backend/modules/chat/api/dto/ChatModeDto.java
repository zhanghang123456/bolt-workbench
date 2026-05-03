package com.bolt.workbench.backend.modules.chat.api.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 保留 chatMode 原始语义，不在 DTO 阶段提前固化模式枚举。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ChatModeDto {

    private String value;
    private Map<String, Object> extra = new LinkedHashMap<>();

    /**
     * 兼容 chatMode 直接传字符串或包一层对象的两种旧输入形式。
     */
    @JsonCreator
    public static ChatModeDto fromJson(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isTextual()) {
            return new ChatModeDto(node.asText(), new LinkedHashMap<>());
        }
        ChatModeDto dto = new ChatModeDto();
        if (node.hasNonNull("value")) {
            dto.setValue(node.get("value").asText());
        }
        node.fields().forEachRemaining(entry -> {
            if (!"value".equals(entry.getKey())) {
                dto.getExtra().put(entry.getKey(), entry.getValue());
            }
        });
        return dto;
    }
}
