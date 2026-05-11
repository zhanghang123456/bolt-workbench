package com.bolt.workbench.backend.modules.model.contract.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class ProviderSettingCookieParserTest {

    /**
     * providers cookie 同样是 URL 编码 JSON，目录链路要能正确恢复 enabled/baseUrl 等设置。
     */
    @Test
    void shouldParseUrlEncodedProviderSettingsCookie() {
        ProviderSettingCookieParser parser = new ProviderSettingCookieParser(new ObjectMapper());

        String encodedCookie =
                "%7B%22OpenAI%22%3A%7B%22enabled%22%3Atrue%2C%22baseUrl%22%3A%22https%3A%2F%2Fapi.openai.com%2Fv1%22%7D%7D";

        var settings = parser.parseRawSettings(encodedCookie);

        assertTrue(Boolean.TRUE.equals(settings.get("OpenAI").getEnabled()));
        assertEquals("https://api.openai.com/v1", settings.get("OpenAI").getBaseUrl());
    }
}
