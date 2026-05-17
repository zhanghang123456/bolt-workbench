package com.bolt.workbench.backend.modules.context.application.selection;

import static org.assertj.core.api.Assertions.assertThat;

import com.bolt.workbench.backend.modules.context.application.ContextProperties;
import com.bolt.workbench.backend.modules.context.application.FileContextSelectionResult;
import com.bolt.workbench.backend.modules.context.application.snapshot.ContextSnapshotBuildCommand;
import com.bolt.workbench.backend.modules.context.application.snapshot.DefaultContextSnapshotAssembler;
import com.bolt.workbench.backend.modules.context.contract.dto.WorkspaceFileInputDto;
import com.bolt.workbench.backend.modules.context.domain.ContextMessage;
import com.bolt.workbench.backend.modules.context.domain.ContextMessageRole;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFile;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileIndex;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectionSource;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotPolicy;
import com.bolt.workbench.backend.modules.context.infrastructure.workspace.WorkspaceFileIndexBuilder;
import com.bolt.workbench.backend.modules.context.infrastructure.workspace.WorkspaceFileMapMapper;
import com.bolt.workbench.backend.modules.context.infrastructure.workspace.WorkspacePathNormalizer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DefaultHeuristicFileSelectionServiceTest {

    private final DefaultHeuristicFileSelectionService service = new DefaultHeuristicFileSelectionService();

    @Test
    void shouldExcludeIgnoredPathsAndPrioritizeLockedFiles() {
        Map<String, WorkspaceFileInputDto> inputs = new LinkedHashMap<>();
        inputs.put("node_modules/pkg/index.ts", new WorkspaceFileInputDto("file", "ignored", false, false, null));
        inputs.put("src/App.tsx", new WorkspaceFileInputDto("file", "app", false, false, null));
        inputs.put("src/Locked.tsx", new WorkspaceFileInputDto("file", "locked", false, true, null));
        WorkspaceFileIndex index = index(inputs);

        List<String> selected = service.select(HeuristicFileSelectionCommand.builder()
                .workspaceFileIndex(index)
                .sanitizedMessages(List.of(new ContextMessage("u-1", ContextMessageRole.USER, "please inspect index.ts", List.of())))
                .maxContextFiles(2)
                .build());

        assertThat(selected).containsExactly("src/Locked.tsx", "src/App.tsx");
        assertThat(selected).doesNotContain("node_modules/pkg/index.ts");
    }

    @Test
    void shouldExposeHeuristicSelectionSourceInContextSnapshot() {
        WorkspaceFileIndex index = index(Map.of(
                "src/App.tsx", new WorkspaceFileInputDto("file", "app", false, false, null)));
        WorkspaceFile appFile = index.findAvailableByRelativePath("src/App.tsx").orElseThrow();

        var snapshot = new DefaultContextSnapshotAssembler().assemble(ContextSnapshotBuildCommand.builder()
                .preparationCommand(com.bolt.workbench.backend.modules.context.application.ContextPreparationCommand.builder()
                        .contextOptimization(true)
                        .files(Map.of())
                        .build())
                .fileSelectionResult(FileContextSelectionResult.builder()
                        .selectedFiles(List.of(appFile))
                        .selectedRelativePaths(List.of("src/App.tsx"))
                        .renderedContextBuffer("<buffer/>")
                        .selectionSource(ContextSelectionSource.HEURISTIC_FALLBACK)
                        .build())
                .policy(ContextSnapshotPolicy.productionDefault())
                .build());

        assertThat(snapshot.getSelectedFiles()).singleElement()
                .extracting("selectionSource")
                .isEqualTo(ContextSelectionSource.HEURISTIC_FALLBACK);
    }

    private WorkspaceFileIndex index(Map<String, WorkspaceFileInputDto> relativeFiles) {
        Map<String, WorkspaceFileInputDto> files = new LinkedHashMap<>();
        relativeFiles.forEach((path, input) -> files.put("/home/project/" + path, input));
        return new WorkspaceFileIndexBuilder(
                new ContextProperties(),
                new WorkspaceFileMapMapper(new WorkspacePathNormalizer()))
                .build(files);
    }
}
