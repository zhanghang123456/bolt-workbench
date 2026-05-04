package com.bolt.workbench.backend.infrastructure.persistence.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JsonColumnMapperTest {

    @Test
    void shouldRoundTripMapToJson() {
        // 验证 JSONB 映射在常见 map 场景可稳定往返。
        JsonColumnMapper mapper = new JsonColumnMapper(new ObjectMapper());
        Map<String, Object> source = Map.of("provider", "openai", "enabled", true, "limit", 42);
        String raw = mapper.toJson(source);
        Map<String, Object> parsed = mapper.toMap(raw);

        assertEquals("openai", parsed.get("provider"));
        assertEquals(true, parsed.get("enabled"));
        assertEquals(42, parsed.get("limit"));
    }

    @Test
    void shouldReturnEmptyMapForBlankJson() {
        JsonColumnMapper mapper = new JsonColumnMapper(new ObjectMapper());
        // 空值读取统一回收为空 map，避免上层频繁空判。
        assertTrue(mapper.toMap(null).isEmpty());
    }
}

