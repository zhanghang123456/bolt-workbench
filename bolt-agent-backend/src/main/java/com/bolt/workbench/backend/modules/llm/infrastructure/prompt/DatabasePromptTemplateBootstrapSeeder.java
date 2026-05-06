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
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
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
     * Seed 不覆盖已有 template_key；只为缺失模板创建默认版本与默认 binding。
     */
    public int seed(List<PromptTemplate> templates) {
        int inserted = 0;
        for (PromptTemplate template : templates) {
            PromptTemplateSeedDescriptor descriptor = PromptTemplateSeedDescriptor.from(template);
            if (templateRepository.existsByTemplateKey(descriptor.templateId())) {
                log.info("Prompt template seed skipped because template_key already exists: {}", descriptor.templateId().value());
                continue;
            }
            seedOne(descriptor);
            inserted++;
        }
        return inserted;
    }

    private void seedOne(PromptTemplateSeedDescriptor descriptor) {
        templateRepository.save(descriptor.toTemplate());
        Long templateDbId = templateRepository.findDatabaseIdByTemplateKey(descriptor.templateId())
                .orElseThrow(() -> new IllegalStateException("Seeded prompt template identity not found: "
                        + descriptor.templateId().value()));
        OffsetDateTime now = OffsetDateTime.now();
        PromptTemplateId templateDbPromptId = PromptTemplateId.of(String.valueOf(templateDbId));
        PromptTemplateVersion version = versionRepository.save(PromptTemplateVersion.builder()
                .templateId(templateDbPromptId)
                .versionNo(1)
                .versionName(descriptor.versionName())
                .content(descriptor.content())
                .rendererType(PromptRendererType.SIMPLE_PLACEHOLDER)
                .variableSchema(Map.of())
                .outputContract(Map.of())
                .contentHash(sha256(descriptor.content()))
                .status(PromptVersionStatus.PUBLISHED)
                .changeNote("Bootstrap seed from PromptTemplates")
                .createdBy("system")
                .createdAt(now)
                .publishedAt(now)
                .build());
        bindingRepository.save(PromptBinding.builder()
                .templateId(templateDbPromptId)
                .versionId(version.getId())
                .priority(0)
                .rolloutPercentage(100)
                .status(PromptBindingStatus.ENABLED)
                .createdAt(now)
                .updatedAt(now)
                .build());
        log.info("Prompt template bootstrap seeded template_key={} versionId={}",
                descriptor.templateId().value(), version.getId());
    }

    private String sha256(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((content == null ? "" : content).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 not available", exception);
        }
    }
}
