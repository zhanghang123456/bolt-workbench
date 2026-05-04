package com.bolt.workbench.backend.infrastructure.persistence.time;

import java.time.OffsetDateTime;

/**
 * 统一数据库时间来源，避免业务层混入多套当前时间策略。
 */
public interface DbTimeProvider {

    OffsetDateTime now();
}

