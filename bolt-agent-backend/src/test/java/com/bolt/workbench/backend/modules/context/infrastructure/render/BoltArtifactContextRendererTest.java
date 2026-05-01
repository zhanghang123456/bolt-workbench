package com.bolt.workbench.backend.modules.context.infrastructure.render;

import static org.assertj.core.api.Assertions.assertThat;

import com.bolt.workbench.backend.modules.context.domain.WorkspaceFile;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFilePath;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileType;
import java.util.List;
import org.junit.jupiter.api.Test;

class BoltArtifactContextRendererTest {

    private final BoltArtifactContextRenderer renderer = new BoltArtifactContextRenderer();

    @Test
    void shouldRenderLegacyBoltArtifactUsingRelativePaths() {
        String rendered = renderer.render(List.of(
                new WorkspaceFile(
                        new WorkspaceFilePath("/home/project/src/App.tsx", "src/App.tsx"),
                        WorkspaceFileType.FILE,
                        "export default function App() {}",
                        false,
                        false,
                        null)));

        assertThat(rendered).contains("<boltArtifact id=\"code-content\" title=\"Code Content\" >");
        assertThat(rendered).contains("<boltAction type=\"file\" filePath=\"src/App.tsx\">");
        assertThat(rendered).doesNotContain("/home/project/src/App.tsx");
    }
}
