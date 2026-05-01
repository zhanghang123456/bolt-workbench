package com.bolt.workbench.backend.modules.context.infrastructure.render;

import com.bolt.workbench.backend.modules.context.domain.WorkspaceFile;
import java.util.List;

/**
 * 定义 Context buffer 的渲染入口，避免后续模块直接拼装 boltArtifact 字符串。
 */
public interface ContextBufferRenderer {

    /**
     * 按给定文件顺序渲染 context buffer，保证最终协议形态集中在单一实现中维护。
     */
    String render(List<WorkspaceFile> files);
}
