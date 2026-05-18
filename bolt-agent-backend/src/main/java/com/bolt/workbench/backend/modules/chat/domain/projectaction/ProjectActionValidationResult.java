package com.bolt.workbench.backend.modules.chat.domain.projectaction;

import lombok.Getter;

/**
 * ProjectAction 校验结果值对象。
 * accepted=true 时 code/message 为 null；rejected 时 code 必填、message 不携带敏感内容。
 */
@Getter
public final class ProjectActionValidationResult {

    private final boolean accepted;
    private final String code;
    private final String message;

    private ProjectActionValidationResult(boolean accepted, String code, String message) {
        this.accepted = accepted;
        this.code = code;
        this.message = message;
    }

    /**
     * 通过校验，无错误码与消息。
     */
    public static ProjectActionValidationResult accepted() {
        return new ProjectActionValidationResult(true, null, null);
    }

    /**
     * 拒绝校验，必须给出机器可识别的错误码；message 用于日志/前端展示，禁止包含凭证。
     */
    public static ProjectActionValidationResult rejected(String code, String message) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("rejected code must not be blank");
        }
        return new ProjectActionValidationResult(false, code, message);
    }

    /**
     * 语义同 !isAccepted()，便于阅读。
     */
    public boolean isRejected() {
        return !accepted;
    }
}
