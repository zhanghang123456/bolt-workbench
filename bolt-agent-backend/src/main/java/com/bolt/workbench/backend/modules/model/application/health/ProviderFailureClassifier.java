package com.bolt.workbench.backend.modules.model.application.health;

import com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory;

/**
 * 将第三方、网络和业务异常归一成稳定失败分类，避免各调用点重复判断。
 */
public interface ProviderFailureClassifier {

    /**
     * 对异常做安全分类，不返回 provider 原始错误正文。
     */
    ProviderFailureCategory classify(Throwable throwable);
}
