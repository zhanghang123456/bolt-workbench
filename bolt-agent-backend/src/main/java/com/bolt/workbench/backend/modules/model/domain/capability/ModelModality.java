package com.bolt.workbench.backend.modules.model.domain.capability;

/**
 * 描述模型输入输出模态，便于统一表达文本与图像等能力范围。
 */
public enum ModelModality {

    TEXT,
    IMAGE,
    AUDIO,
    VIDEO,
    EMBEDDING,
    STRUCTURED_DATA
}
