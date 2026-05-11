package com.bolt.workbench.backend.contract.parser;

import com.bolt.workbench.backend.common.constants.CookieNames;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import java.util.Collections;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class BoltContractCookieParser {

    private static final TypeReference<Map<String, String>> API_KEYS_TYPE = new TypeReference<>() {
    };
    private final ObjectMapper objectMapper;

    public Map<String, String> parseApiKeys(RequestContext requestContext) {
        return parseApiKeys(requestContext.getCookies().get(CookieNames.API_KEYS));
    }

    public Map<String, String> parseApiKeys(String rawCookieValue) {
        if (isBlank(rawCookieValue)) {
            return Collections.emptyMap();
        }
        return readValue(decodeCookieValue(rawCookieValue), API_KEYS_TYPE, Collections.emptyMap());
    }

    public String parseDefaultProvider(RequestContext requestContext) {
        String defaultProviderCookie = requestContext.getCookies().get(CookieNames.DEFAULT_PROVIDER);
        String selectedProviderCookie = requestContext.getCookies().get("selectedProvider");
        return parseDefaultProvider(defaultProviderCookie, selectedProviderCookie);
    }

    public String parseDefaultProvider(String defaultProviderCookie, String selectedProviderCookie) {
        if (!isBlank(defaultProviderCookie)) {
            return defaultProviderCookie;
        }
        return isBlank(selectedProviderCookie) ? null : selectedProviderCookie;
    }

    private <T> T readValue(String rawValue, TypeReference<T> typeReference, T fallback) {
        try {
            return objectMapper.readValue(rawValue, typeReference);
        } catch (Exception exception) {
            log.warn(
                    "Failed to parse bolt cookie payload, cookieType={}, payloadLength={}",
                    typeReference.getType(),
                    rawValue == null ? 0 : rawValue.length(),
                    exception);
            return fallback;
        }
    }

    /**
     * 前端通过 js-cookie 写入的 JSON cookie 默认是 URL 编码的，后端解析前需先解码。
     */
    private String decodeCookieValue(String rawValue) {
        try {
            return URLDecoder.decode(rawValue, StandardCharsets.UTF_8);
        } catch (Exception exception) {
            return rawValue;
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
