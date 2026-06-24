package com.bolt.workbench.backend.modules.workspace.infrastructure.storage;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;

/**
 * Source-only workspace snapshot 的执行摘要。
 */
@Getter
@Builder
@AllArgsConstructor
public class WorkspaceSnapshotResult {

    public static final String SOURCE_ONLY_SCOPE = "source_only";

    private final String snapshotScope;
    private final int copiedFileCount;
    private final int skippedDirectoryCount;
    private final int skippedSpecialNodeCount;
    private final List<String> skippedTopLevelPaths;
}
