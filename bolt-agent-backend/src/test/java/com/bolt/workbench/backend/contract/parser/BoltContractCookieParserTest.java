package com.bolt.workbench.backend.contract.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class BoltContractCookieParserTest {

    /**
     * 前端通过 js-cookie 写入的 apiKeys cookie 是 URL 编码 JSON，后端应先解码再解析。
     */
    @Test
    void shouldParseUrlEncodedApiKeysCookie() {
        BoltContractCookieParser parser = new BoltContractCookieParser(new ObjectMapper());

        String encodedCookie = "%7B%22OpenAI%22%3A%22sk-live-test%22%7D";

        assertEquals("sk-live-test", parser.parseApiKeys(encodedCookie).get("OpenAI"));
    }
}
