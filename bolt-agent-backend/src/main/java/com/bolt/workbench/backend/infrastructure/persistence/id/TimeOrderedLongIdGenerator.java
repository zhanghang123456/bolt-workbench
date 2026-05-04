package com.bolt.workbench.backend.infrastructure.persistence.id;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/**
 * 生成近似时间有序的 Long ID，便于数据库索引局部有序写入。
 */
@Component
public class TimeOrderedLongIdGenerator implements IdGenerator {

    private final AtomicLong sequence = new AtomicLong(seed());

    @Override
    public Long nextId() {
        // 使用单调递增序列保证进程内唯一，避免并发下重复 ID。
        return sequence.incrementAndGet();
    }

    private static long seed() {
        return Instant.now().toEpochMilli() << 20;
    }
}

