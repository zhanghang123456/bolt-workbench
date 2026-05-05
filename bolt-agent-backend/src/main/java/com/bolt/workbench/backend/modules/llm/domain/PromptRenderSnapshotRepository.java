package com.bolt.workbench.backend.modules.llm.domain;

import java.util.List;
import java.util.Optional;

/**
 * Prompt 渲染快照仓储接口，用于运行记录与后续排查回放。
 */
public interface PromptRenderSnapshotRepository {

    PromptRenderSnapshot save(PromptRenderSnapshot snapshot);

    Optional<PromptRenderSnapshot> findById(String id);

    List<PromptRenderSnapshot> findByRunId(String runId);
}
