package com.bolt.workbench.backend.modules.context.infrastructure.workspace;

import static org.assertj.core.api.Assertions.assertThat;

import com.bolt.workbench.backend.modules.context.application.ContextProperties;
import com.bolt.workbench.backend.modules.context.contract.dto.WorkspaceFileInputDto;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileIndex;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WorkspaceFileIndexBuilderTest {

    private final WorkspacePathNormalizer pathNormalizer = new WorkspacePathNormalizer();
    private final WorkspaceFileMapMapper fileMapMapper = new WorkspaceFileMapMapper(pathNormalizer);

    @Test
    void shouldSupportAbsoluteAndRelativeLookup() {
        WorkspaceFileIndex index = newBuilder(120000).build(Map.of(
                "/home/project/src/App.tsx", file("export default function App() {}", false)));

        assertThat(index.findByAbsolutePath("/home/project/src/App.tsx")).isPresent();
        assertThat(index.findByRelativePath("src/App.tsx")).isPresent();
        assertThat(index.findAvailableByAbsolutePath("/home/project/src/App.tsx")).isPresent();
        assertThat(index.findAvailableByRelativePath("src/App.tsx")).isPresent();
        assertThat(index.getAvailableAbsolutePaths()).containsExactly("/home/project/src/App.tsx");
        assertThat(index.getAvailableRelativePaths()).containsExactly("src/App.tsx");
    }

    @Test
    void shouldNormalizeRelativeInputPathIntoAbsoluteAndRelativeIndexes() {
        WorkspaceFileIndex index = newBuilder(120000).build(Map.of(
                "src/App.tsx", file("export default function App() {}", false)));

        assertThat(index.findByAbsolutePath("/home/project/src/App.tsx")).isPresent();
        assertThat(index.findByRelativePath("src/App.tsx")).isPresent();
        assertThat(index.getAvailableAbsolutePaths()).containsExactly("/home/project/src/App.tsx");
    }

    @Test
    void shouldFilterIgnoredBinaryFolderNullContentAndOversizedFilesFromAvailableLists() {
        Map<String, WorkspaceFileInputDto> files = new LinkedHashMap<>();
        files.put("/home/project/src/App.tsx", file("ok", false));
        files.put("/home/project/node_modules/react/index.js", file("module.exports = {};", false));
        files.put("/home/project/.git/config", file("[core]", false));
        files.put("/home/project/dist/app.js", file("console.log('dist');", false));
        files.put("/home/project/build/app.js", file("console.log('build');", false));
        files.put("/home/project/logs/debug.log", file("debug", false));
        files.put("/home/project/package-lock.json", file("{}", false));
        files.put("/home/project/src/logo.png", file("binary", true));
        files.put("/home/project/src/Empty.ts", file(null, false));
        files.put("/home/project/src/Folder", folder());
        files.put("/home/project/src/Large.ts", file("01234567890", false));

        WorkspaceFileIndex index = newBuilder(10).build(files);

        assertThat(index.getAvailableAbsolutePaths()).containsExactly("/home/project/src/App.tsx");
        assertThat(index.getAvailableRelativePaths()).containsExactly("src/App.tsx");
        assertThat(index.findByRelativePath("node_modules/react/index.js")).isPresent();
        assertThat(index.findAvailableByRelativePath("node_modules/react/index.js")).isEmpty();
        assertThat(index.findAvailableByRelativePath(".git/config")).isEmpty();
        assertThat(index.findAvailableByRelativePath("dist/app.js")).isEmpty();
        assertThat(index.findAvailableByRelativePath("build/app.js")).isEmpty();
        assertThat(index.findAvailableByRelativePath("logs/debug.log")).isEmpty();
        assertThat(index.findAvailableByRelativePath("package-lock.json")).isEmpty();
        assertThat(index.findAvailableByRelativePath("src/logo.png")).isEmpty();
        assertThat(index.findAvailableByRelativePath("src/Empty.ts")).isEmpty();
        assertThat(index.findAvailableByRelativePath("src/Folder")).isEmpty();
        assertThat(index.findAvailableByRelativePath("src/Large.ts")).isEmpty();
    }

    private WorkspaceFileIndexBuilder newBuilder(int maxFileSizeChars) {
        ContextProperties properties = new ContextProperties();
        properties.setMaxFileSizeChars(maxFileSizeChars);
        return new WorkspaceFileIndexBuilder(properties, fileMapMapper);
    }

    private WorkspaceFileInputDto file(String content, boolean binary) {
        return new WorkspaceFileInputDto("file", content, binary, false, null);
    }

    private WorkspaceFileInputDto folder() {
        return new WorkspaceFileInputDto("folder", null, false, false, null);
    }
}
