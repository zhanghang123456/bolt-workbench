package com.bolt.workbench.backend.modules.context.infrastructure.workspace;

import static org.assertj.core.api.Assertions.assertThat;

import com.bolt.workbench.backend.modules.context.domain.WorkspaceFilePath;
import org.junit.jupiter.api.Test;

class WorkspacePathNormalizerTest {

    private final WorkspacePathNormalizer normalizer = new WorkspacePathNormalizer();

    @Test
    void shouldConvertAbsolutePathToRelativePath() {
        WorkspaceFilePath normalized = normalizer.normalize("/home/project/src/App.tsx");

        assertThat(normalized.getAbsolutePath()).isEqualTo("/home/project/src/App.tsx");
        assertThat(normalized.getRelativePath()).isEqualTo("src/App.tsx");
    }

    @Test
    void shouldConvertRelativePathToAbsolutePath() {
        WorkspaceFilePath normalized = normalizer.normalize("src/App.tsx");

        assertThat(normalized.getAbsolutePath()).isEqualTo("/home/project/src/App.tsx");
        assertThat(normalized.getRelativePath()).isEqualTo("src/App.tsx");
    }
}
