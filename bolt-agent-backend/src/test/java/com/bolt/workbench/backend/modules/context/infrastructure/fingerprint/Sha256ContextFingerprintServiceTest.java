package com.bolt.workbench.backend.modules.context.infrastructure.fingerprint;

import static org.assertj.core.api.Assertions.assertThat;

import com.bolt.workbench.backend.modules.context.application.ContextPreparationCommand;
import com.bolt.workbench.backend.modules.context.contract.dto.WorkspaceFileInputDto;
import com.bolt.workbench.backend.modules.context.domain.ContextMessage;
import com.bolt.workbench.backend.modules.context.domain.ContextMessageRole;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextInputFingerprint;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class Sha256ContextFingerprintServiceTest {

    private final Sha256ContextFingerprintService service = new Sha256ContextFingerprintService();

    @Test
    void shouldGenerateSameCombinedHashForSameInput() {
        // 相同输入必须生成相同 combinedHash，供后续 snapshot 复用判断。
        ContextPreparationCommand command = baseCommand(filesInOrder("src/App.tsx", "src/main.ts"));

        ContextInputFingerprint left = service.calculate(command);
        ContextInputFingerprint right = service.calculate(command);

        assertThat(left.getCombinedHash()).isEqualTo(right.getCombinedHash());
    }

    @Test
    void shouldIgnoreWorkspaceFileOrder() {
        // workspaceIndexHash 按归一化路径排序，避免 Map 插入顺序造成误判。
        ContextInputFingerprint left = service.calculate(baseCommand(filesInOrder("src/App.tsx", "src/main.ts")));
        ContextInputFingerprint right = service.calculate(baseCommand(filesInOrder("src/main.ts", "src/App.tsx")));

        assertThat(left.getWorkspaceIndexHash()).isEqualTo(right.getWorkspaceIndexHash());
        assertThat(left.getCombinedHash()).isEqualTo(right.getCombinedHash());
    }

    @Test
    void shouldIgnoreIgnoredPathOrder() {
        // ignoredPathsHash 只表达被忽略路径集合，排序变化不应影响结果。
        ContextInputFingerprint left = service.calculate(baseCommand(filesInOrder("node_modules/a.js", "dist/b.js")));
        ContextInputFingerprint right = service.calculate(baseCommand(filesInOrder("dist/b.js", "node_modules/a.js")));

        assertThat(left.getIgnoredPathsHash()).isEqualTo(right.getIgnoredPathsHash());
    }

    @Test
    void shouldChangeRuntimeOptionsHashWhenContextOptionChanges() {
        // context 相关运行选项变化必须反映到 runtimeOptionsHash。
        ContextPreparationCommand left = baseCommand(filesInOrder("src/App.tsx"));
        ContextPreparationCommand right = baseCommand(filesInOrder("src/App.tsx"));
        right.setMaxContextFiles(9);

        assertThat(service.calculate(left).getRuntimeOptionsHash())
                .isNotEqualTo(service.calculate(right).getRuntimeOptionsHash());
    }

    private ContextPreparationCommand baseCommand(Map<String, WorkspaceFileInputDto> files) {
        return ContextPreparationCommand.builder()
                .messages(List.of(new ContextMessage("m1", ContextMessageRole.USER, "hello", List.of())))
                .files(files)
                .modelSelection(new ModelSelection("OpenAI", "gpt-5"))
                .contextOptimization(true)
                .maxContextFiles(5)
                .recentMessageWindow(3)
                .options(LlmExecutionOptions.builder().temperature(0.2).maxTokens(1024).build())
                .build();
    }

    private Map<String, WorkspaceFileInputDto> filesInOrder(String firstPath, String secondPath) {
        return Map.of(
                firstPath, new WorkspaceFileInputDto("file", firstPath + " content", false, false, null),
                secondPath, new WorkspaceFileInputDto("file", secondPath + " content", false, false, null));
    }

    private Map<String, WorkspaceFileInputDto> filesInOrder(String onlyPath) {
        return Map.of(onlyPath, new WorkspaceFileInputDto("file", onlyPath + " content", false, false, null));
    }
}
