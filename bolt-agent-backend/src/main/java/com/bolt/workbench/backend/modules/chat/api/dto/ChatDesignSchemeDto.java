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
 * 兼容 designScheme 的字符串或对象输入，保持样式方案原始信息。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ChatDesignSchemeDto {

    private String value;
    private Map<String, Object> extra = new LinkedHashMap<>();

    /**
     * 兼容旧前端直接传值和新结构对象两种设计方案写法。
     */
    @JsonCreator
    public static ChatDesignSchemeDto fromJson(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isTextual()) {
            return new ChatDesignSchemeDto(node.asText(), new LinkedHashMap<>());
        }
        ChatDesignSchemeDto dto = new ChatDesignSchemeDto();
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
