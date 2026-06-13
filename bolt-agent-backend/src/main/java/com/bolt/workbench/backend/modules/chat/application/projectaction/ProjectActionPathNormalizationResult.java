package com.bolt.workbench.backend.modules.chat.application.projectaction;

import lombok.Builder;
import lombok.Value;

/**
 * filePath 归一化结果：accepted/rejected、normalized path 与拒绝原因一并返回。
 * 这是后端唯一的 filePath 安全边界输出。
 */
@Value
@Builder
public class ProjectActionPathNormalizationResult {

    /** 是否接受；false 时表示拒绝。 */
    boolean accepted;

    /** 归一化后的项目相对路径；仅 accepted 时有值。 */
    String normalizedFilePath;

    /** 拒绝原因码；仅 rejected 时有值。 */
    String errorCode;

    /** 拒绝原因文案；仅 rejected 时有值。 */
    String errorMessage;

    /**
     * 构造接受结果。
     */
    public static ProjectActionPathNormalizationResult accepted(String normalizedFilePath) {
        if (normalizedFilePath == null || normalizedFilePath.isBlank()) {
            throw new IllegalArgumentException("normalizedFilePath must not be blank");
        }
        return ProjectActionPathNormalizationResult.builder()
                .accepted(true)
                .normalizedFilePath(normalizedFilePath)
                .build();
    }

    /**
     * 构造拒绝结果。
     */
    public static ProjectActionPathNormalizationResult rejected(String errorCode, String errorMessage) {
        if (errorCode == null || errorCode.isBlank()) {
            throw new IllegalArgumentException("errorCode must not be blank");
        }
        return ProjectActionPathNormalizationResult.builder()
                .accepted(false)
                .errorCode(errorCode)
                .errorMessage(errorMessage)
                .build();
    }

    /**
     * 语义同 !isAccepted()。
     */
    public boolean isRejected() {
        return !accepted;
    }
}
