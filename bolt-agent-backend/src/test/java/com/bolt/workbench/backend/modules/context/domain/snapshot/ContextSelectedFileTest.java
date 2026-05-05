package com.bolt.workbench.backend.modules.context.domain.snapshot;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileType;
import org.junit.jupiter.api.Test;

class ContextSelectedFileTest {

    @Test
    void shouldDetectSelectedButNotIncluded() {
        // 文件可被选择器选中但因过滤、截断或预算限制未进入 buffer。
        ContextSelectedFile file = ContextSelectedFile.builder()
                .path("src/App.tsx")
                .normalizedPath("src/App.tsx")
                .fileType(WorkspaceFileType.FILE)
                .selectionSource(ContextSelectionSource.LLM_SELECTOR)
                .selected(true)
                .included(false)
                .truncated(true)
                .build();

        assertTrue(file.selectedButNotIncluded());
        assertFalse(file.includedWithoutSelector());
        assertTrue(file.isTruncated());
    }

    @Test
    void shouldDetectIncludedWithoutSelector() {
        // 用户锁定或系统必需文件即使未经过 LLM selector，也可以进入 buffer。
        ContextSelectedFile file = ContextSelectedFile.builder()
                .path("README.md")
                .normalizedPath("README.md")
                .fileType(WorkspaceFileType.FILE)
                .selectionSource(ContextSelectionSource.USER_ATTACHED)
                .selected(false)
                .included(true)
                .build();

        assertFalse(file.selectedButNotIncluded());
        assertTrue(file.includedWithoutSelector());
    }
}
