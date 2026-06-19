package com.bolt.workbench.backend.infrastructure.persistence.time;

import java.time.Clock;
import java.time.OffsetDateTime;
import org.springframework.stereotype.Component;

/**
 * 使用系统时钟提供数据库时间实现。
 */
@Component
public class SystemDbTimeProvider implements DbTimeProvider {

    private final Clock clock = Clock.systemUTC();

    @Override
    public OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
