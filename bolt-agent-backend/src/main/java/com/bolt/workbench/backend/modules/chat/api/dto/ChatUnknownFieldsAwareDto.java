package com.bolt.workbench.backend.modules.chat.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Getter;

/**
 * 为兼容 DTO 统一保留未知字段容器，避免旧前端附带扩展字段时反序列化失败。
 */
@Getter
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
abstract class ChatUnknownFieldsAwareDto {

    @JsonSetter(nulls = Nulls.AS_EMPTY)
    private Map<String, Object> extra = new LinkedHashMap<>();

    /**
     * 收集未显式建模的请求字段，供后续归一化阶段按需消费。
     */
    @JsonAnySetter
    public void putExtraField(String name, Object value) {
        extra.put(name, value);
    }
}
