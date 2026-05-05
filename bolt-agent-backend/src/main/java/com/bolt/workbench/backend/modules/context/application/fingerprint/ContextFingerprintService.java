package com.bolt.workbench.backend.modules.context.application.fingerprint;

import com.bolt.workbench.backend.modules.context.application.ContextPreparationCommand;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextInputFingerprint;

/**
 * 为 ContextPreparation 输入生成稳定指纹，供后续 snapshot 复用与比较。
 */
public interface ContextFingerprintService {

    /**
     * 基于命令中的消息、文件索引、模型与上下文运行选项计算多维 hash。
     */
    ContextInputFingerprint calculate(ContextPreparationCommand command);
}
