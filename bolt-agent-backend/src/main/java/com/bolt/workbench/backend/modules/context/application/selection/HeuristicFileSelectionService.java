package com.bolt.workbench.backend.modules.context.application.selection;

import java.util.List;

/**
 * 文件选择最终降级入口，主备 LLM 均失败时返回可控的 relative path 列表。
 */
public interface HeuristicFileSelectionService {

    /**
     * 选择文件时必须遵守 workspace available 视图，确保 ignored path 不进入结果。
     */
    List<String> select(HeuristicFileSelectionCommand command);
}
