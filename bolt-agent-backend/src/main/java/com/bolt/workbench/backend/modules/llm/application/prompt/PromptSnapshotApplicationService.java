package com.bolt.workbench.backend.modules.llm.application.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptRenderContext;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderSnapshot;
import java.util.List;

/**
 * Prompt 渲染快照应用服务，用于记录运行链路与后续排查回放。
 */
public interface PromptSnapshotApplicationService {

    PromptRenderSnapshot recordSnapshot(PromptRenderResult renderResult, PromptRenderContext context);

    List<PromptRenderSnapshot> findByRunId(String runId);
}
