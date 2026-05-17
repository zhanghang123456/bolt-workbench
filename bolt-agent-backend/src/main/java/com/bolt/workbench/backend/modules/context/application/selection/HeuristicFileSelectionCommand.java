package com.bolt.workbench.backend.modules.context.application.selection;

import com.bolt.workbench.backend.modules.context.domain.CodeContextBuffer;
import com.bolt.workbench.backend.modules.context.domain.ContextMessage;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileIndex;
import java.util.List;
import lombok.Builder;
import lombok.Value;

/**
 * 启发式文件选择输入，只包含 workspace 索引、历史 buffer 与本轮消息。
 */
@Value
@Builder
public class HeuristicFileSelectionCommand {
    WorkspaceFileIndex workspaceFileIndex;
    CodeContextBuffer currentCodeContextBuffer;
    List<ContextMessage> sanitizedMessages;
    Integer maxContextFiles;
}
