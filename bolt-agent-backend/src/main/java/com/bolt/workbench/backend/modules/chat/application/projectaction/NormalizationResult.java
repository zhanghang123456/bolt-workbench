package com.bolt.workbench.backend.modules.chat.application.projectaction;

import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectAction;
import java.util.Collections;
import java.util.List;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Normalizer 输出：通过校验的 canonical action 与被拒绝的记录。
 * accepted/rejected 不保证顺序与输入 artifact 顺序一致，但同一 artifact 内部维持顺序。
 */
@Getter
@RequiredArgsConstructor
public class NormalizationResult {

    private final List<ProjectAction> accepted;
    private final List<RejectedProjectAction> rejected;

    public static NormalizationResult empty() {
        return new NormalizationResult(Collections.emptyList(), Collections.emptyList());
    }
}
