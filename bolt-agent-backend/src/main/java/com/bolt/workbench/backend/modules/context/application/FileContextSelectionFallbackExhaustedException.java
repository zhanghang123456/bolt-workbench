package com.bolt.workbench.backend.modules.context.application;

import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import lombok.Getter;

/**
 * 文件选择主备 provider 均失败时的内部异常，用于把已尝试的备用模型带回最终降级记录。
 */
@Getter
public class FileContextSelectionFallbackExhaustedException extends RuntimeException {

    private final ModelSelection backupSelection;

    /**
     * 保留 backup provider/model 安全事实，不携带 prompt 或文件正文。
     */
    public FileContextSelectionFallbackExhaustedException(String message, ModelSelection backupSelection, Throwable cause) {
        super(message, cause);
        this.backupSelection = backupSelection;
    }
}
