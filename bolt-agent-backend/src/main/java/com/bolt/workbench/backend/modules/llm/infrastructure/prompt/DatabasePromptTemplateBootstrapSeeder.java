package com.bolt.workbench.backend.modules.llm.infrastructure.prompt;

import com.bolt.workbench.backend.modules.llm.application.prompt.PromptProperties;
import com.bolt.workbench.backend.modules.llm.domain.PromptBinding;
import com.bolt.workbench.backend.modules.llm.domain.PromptBindingRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptBindingStatus;
import com.bolt.workbench.backend.modules.llm.domain.PromptRendererType;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersionRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptVersionStatus;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.repository.MyBatisPromptTemplateRepository;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 将现有内存 PromptTemplates 以 template + v1 published version + default binding 写入数据库。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DatabasePromptTemplateBootstrapSeeder {

    private final PromptProperties promptProperties;
    private final MyBatisPromptTemplateRepository templateRepository;
    private final PromptTemplateVersionRepository versionRepository;
    private final PromptBindingRepository bindingRepository;
    // T06 第四阶段：seed 写入版本 contentHash 走统一 PromptChecksumCalculator，与主 render/publication 链路同算法，便于 snapshot 比对。
    private final PromptChecksumCalculator checksumCalculator;

    /**
     * 根据配置执行 seed；默认 best-effort，不因数据库不可用破坏旧内存 fallback。
     */
    public void seedIfConfigured() {
        PromptSeedProperties seedProperties = PromptSeedProperties.from(promptProperties);
        if (!seedProperties.enabled() || !seedProperties.seedOnEmpty()) {
            log.info("Prompt template bootstrap seed disabled by configuration.");
            return;
        }
        try {
            seed(PromptTemplates.builtIns());
        } catch (RuntimeException ex) {
            log.warn("Prompt template bootstrap seed failed: {}", ex.getMessage());
            if (seedProperties.strict()) {
                throw ex;
            }
        }
    }

    /**
     * Seed 不覆盖已有自定义版本；会补齐缺失 template、published version 与默认 binding。
     */
    public int seed(List<PromptTemplate> templates) {
        int changed = 0;
        for (PromptTemplate template : templates) {
            PromptTemplateSeedDescriptor descriptor = PromptTemplateSeedDescriptor.from(template);
            if (seedOne(descriptor)) {
                changed++;
            }
        }
        return changed;
    }

    /**
     * 单模板 seed 会逐项修复 template、version、binding，避免“template 存在但不可解析”。
     */
    private boolean seedOne(PromptTemplateSeedDescriptor descriptor) {
        boolean changed = false;
        if (!templateRepository.existsByTemplateKey(descriptor.templateId())) {
            templateRepository.save(descriptor.toTemplate());
            changed = true;
        }
        Long templateDbId = templateRepository.findDatabaseIdByTemplateKey(descriptor.templateId())
                .orElseThrow(() -> new IllegalStateException("Seeded prompt template identity not found: "
                        + descriptor.templateId().value()));
        PromptTemplateId templateDbPromptId = PromptTemplateId.of(String.valueOf(templateDbId));
        PromptTemplateVersion version = resolvePublishedVersion(descriptor, templateDbPromptId);
        if (version.getId() == null || version.getId().isBlank()) {
            version = versionRepository.save(version);
            changed = true;
        }
        if (bindingRepository.findByTemplateId(templateDbPromptId).stream()
                .noneMatch(binding -> binding.getStatus() == PromptBindingStatus.ENABLED)) {
            createDefaultBinding(templateDbPromptId, version);
            changed = true;
        }
        log.info("Prompt template bootstrap checked template_key={} versionId={} changed={}",
                descriptor.templateId().value(), version.getId(), changed);
        return changed;
    }

    /**
     * 优先保留已有 published 版本；只有没有可用版本时才创建内置 seed 版本。
     */
    private PromptTemplateVersion resolvePublishedVersion(
            PromptTemplateSeedDescriptor descriptor,
            PromptTemplateId templateDbPromptId) {
        List<PromptTemplateVersion> existing = versionRepository.findByTemplateId(templateDbPromptId);
        Optional<PromptTemplateVersion> published = existing.stream()
                .filter(version -> version.getStatus() == PromptVersionStatus.PUBLISHED)
                .filter(version -> version.getContent() != null && !version.getContent().isBlank())
                .max(Comparator.comparingInt(version -> version.getVersionNo() == null ? 0 : version.getVersionNo()));
        if (published.isPresent()) {
            return published.get();
        }
        int nextVersionNo = existing.stream()
                .map(PromptTemplateVersion::getVersionNo)
                .filter(java.util.Objects::nonNull)
                .max(Integer::compareTo)
                .orElse(0) + 1;
        OffsetDateTime now = OffsetDateTime.now();
        return PromptTemplateVersion.builder()
                .templateId(templateDbPromptId)
                .versionNo(nextVersionNo)
                .versionName(nextVersionNo == 1 ? descriptor.versionName() : "seed-v" + nextVersionNo)
                .content(descriptor.content())
                .rendererType(descriptor.rendererType() == null
                        ? PromptRendererType.SIMPLE_PLACEHOLDER
                        : descriptor.rendererType())
                .variableSchema(Map.of())
                .outputContract(outputContract(descriptor))
                .contentHash(checksumCalculator.sha256(descriptor.content()))
                .status(PromptVersionStatus.PUBLISHED)
                .changeNote("Bootstrap seed from PromptTemplates")
                .createdBy("system")
                .createdAt(now)
                .publishedAt(now)
                .build();
    }

    /**
     * 默认 binding 覆盖全量流量，后续自定义绑定可通过更高优先级替换。
     */
    private void createDefaultBinding(PromptTemplateId templateDbPromptId, PromptTemplateVersion version) {
        OffsetDateTime now = OffsetDateTime.now();
        bindingRepository.save(PromptBinding.builder()
                .templateId(templateDbPromptId)
                .versionId(version.getId())
                .priority(0)
                .rolloutPercentage(100)
                .status(PromptBindingStatus.ENABLED)
                .createdAt(now)
                .updatedAt(now)
                .build());
    }

    /**
     * 在 chat 主模板版本中记录当前输出契约；build profile 使用 native ProjectAction tools。
     */
    private Map<String, Object> outputContract(PromptTemplateSeedDescriptor descriptor) {
        String key = descriptor.templateId().value();
        if (PromptTemplates.CHAT_MAIN_SYSTEM_NATIVE_TOOLS_ID.value().equals(key)) {
            return Map.of(
                    "protocol", "native-project-action-tools-v1",
                    "nativeToolMode", true,
                    "toolDescriptorVersion", "project-action.v1",
                    "tools", List.of("project_write_file", "project_run_command"));
        }
        if (key.startsWith("chat.main")) {
            return Map.of(
                    "protocol", "assistant-visible-text",
                    "nativeToolMode", false);
        }
        return Map.of();
    }
}
