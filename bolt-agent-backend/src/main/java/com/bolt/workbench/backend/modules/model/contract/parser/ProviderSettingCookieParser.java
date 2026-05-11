package com.bolt.workbench.backend.modules.model.contract.parser;

import com.bolt.workbench.backend.common.constants.CookieNames;
import com.bolt.workbench.backend.modules.model.api.dto.ProviderSettingDto;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class ProviderSettingCookieParser {

    private static final TypeReference<Map<String, ProviderSettingDto>> PROVIDER_SETTINGS_TYPE = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    public Map<String, ProviderSettingDto> parseCookieSettings(Map<String, String> cookies) {
        if (cookies == null || cookies.isEmpty()) {
            return Collections.emptyMap();
        }
        return parseRawSettings(cookies.get(CookieNames.PROVIDERS));
    }

    public Map<String, ProviderSettingDto> parseRawSettings(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            Map<String, ProviderSettingDto> value = objectMapper.readValue(decodeCookieValue(rawValue), PROVIDER_SETTINGS_TYPE);
            return value == null ? Collections.emptyMap() : new LinkedHashMap<>(value);
        } catch (Exception exception) {
            return Collections.emptyMap();
        }
    }

    /**
     * provider setting cookie 由前端 URL 编码写入，这里统一先解码再做 JSON 反序列化。
     */
    private String decodeCookieValue(String rawValue) {
        try {
            return URLDecoder.decode(rawValue, StandardCharsets.UTF_8);
        } catch (Exception exception) {
            return rawValue;
        }
    }
}
