package com.bolt.workbench.backend.infrastructure.persistence.time;

import java.time.Clock;
import java.time.OffsetDateTime;
import org.springframework.stereotype.Component;

/**
 * 当前阶段以统一系统时钟模拟 DB 时间，后续可替换为 DB 返回时间。
 */
@Component
public class SystemDbTimeProvider implements DbTimeProvider {

    private final Clock clock = Clock.systemUTC();

    @Override
    public OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}

