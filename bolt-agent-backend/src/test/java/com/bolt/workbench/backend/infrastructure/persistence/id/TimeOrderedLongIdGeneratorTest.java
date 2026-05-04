package com.bolt.workbench.backend.infrastructure.persistence.id;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TimeOrderedLongIdGeneratorTest {

    @Test
    void shouldGenerateUniqueAndIncreasingIds() {
        // 验证统一 ID 生成器在批量生成时具备唯一性与单调递增特征。
        TimeOrderedLongIdGenerator generator = new TimeOrderedLongIdGenerator();
        Set<Long> values = new HashSet<>();
        long previous = Long.MIN_VALUE;
        for (int i = 0; i < 2000; i++) {
            long current = generator.nextId();
            values.add(current);
            assertTrue(current > previous);
            previous = current;
        }
        assertEquals(2000, values.size());
    }
}

