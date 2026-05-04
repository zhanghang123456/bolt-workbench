package com.bolt.workbench.backend.modules.chat.domain.repository;

import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunUsageRecord;

/**
 * ChatRun usage 仓储边界，隔离 usage 表结构与上游调用方。
 */
public interface ChatRunUsageRepository {

    ChatRunUsageRecord create(ChatRunUsageRecord usageRecord);

    ChatRunUsageRecord upsertByRunId(ChatRunUsageRecord usageRecord);
}

