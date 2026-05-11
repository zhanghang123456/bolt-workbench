package com.bolt.workbench.backend.modules.model.infrastructure.capability;

import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;

import java.util.List;
import java.util.Optional;

/**
 * 统一抽象单一能力来源的读取接口，便于组合解析链按来源扩展与测试。
 */
public interface ModelCapabilityResolver {

    /**
     * 按 provider + model 读取当前来源的能力画像，不命中时返回空而不是伪造结果。
     */
    Optional<ModelCapabilityProfile> resolve(String provider, String model);

    /**
     * 按 provider 列出当前来源已知的模型能力，用于组合解析器收集候选模型集合。
     */
    List<ModelCapabilityProfile> listByProvider(String provider);
}
