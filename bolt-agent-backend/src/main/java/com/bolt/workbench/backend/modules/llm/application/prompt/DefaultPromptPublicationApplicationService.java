package com.bolt.workbench.backend.modules.llm.application.prompt;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.llm.domain.PromptBinding;
import com.bolt.workbench.backend.modules.llm.domain.PromptBindingRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptBindingStatus;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderSnapshot;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderSnapshotRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptRendererType;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersionRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptVersionStatus;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptChecksumCalculator;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;

/**
 * 默认 Prompt 发布服务。管理 API 的版本发布、回滚与禁用 binding 必须经由本服务。
 */
@RequiredArgsConstructor
public class DefaultPromptPublicationApplicationService implements PromptPublicationApplicationService {

    private final PromptTemplateRepository templateRepository;
    private final PromptTemplateVersionRepository versionRepository;
    private final PromptBindingRepository bindingRepository;
    private final PromptRenderSnapshotRepository snapshotRepository;
    private final PromptCacheInvalidator cacheInvalidator;
    private final PromptChecksumCalculator checksumCalculator;

    @Override
    public List<PromptTemplate> listTemplates() {
        return templateRepository.findAll();
    }

    @Override
    public PromptTemplateDetail getTemplateDetail(PromptTemplateId templateKey) {
        PromptTemplate template = requireTemplate(templateKey);
        PromptTemplateId storageId = requireStorageId(templateKey);
        return new PromptTemplateDetail(
                template,
                storageId,
                versionRepository.findByTemplateId(storageId),
                bindingRepository.findByTemplateId(storageId));
    }

    @Override
    public PromptTemplateVersion createDraftVersion(CreateVersionCommand command) {
        validateCreateVersionCommand(command);
        PromptTemplateId storageId = ensureStorageTemplate(command.templateKey(), command.templateType());
        int nextVersionNo = versionRepository.findByTemplateId(storageId).stream()
                .map(PromptTemplateVersion::getVersionNo)
                .filter(versionNo -> versionNo != null)
                .max(Integer::compareTo)
                .orElse(0) + 1;
        return versionRepository.save(PromptTemplateVersion.builder()
                .templateId(storageId)
                .versionNo(nextVersionNo)
                .versionName(StringUtils.hasText(command.versionName()) ? command.versionName() : "v" + nextVersionNo)
                .content(command.content())
                .rendererType(PromptRendererType.SIMPLE_PLACEHOLDER)
                .variableSchema(nullToEmpty(command.variableSchema()))
                .outputContract(nullToEmpty(command.outputContract()))
                .contentHash(checksumCalculator.sha256(command.content()))
                .status(PromptVersionStatus.DRAFT)
                .changeNote(command.changeNote())
                .createdBy(command.createdBy())
                .createdAt(OffsetDateTime.now())
                .build());
    }

    @Override
    public PromptTemplateVersion publishVersion(String versionId) {
        PromptTemplateVersion version = versionRepository.findById(requireText(versionId, "versionId"))
                .orElseThrow(() -> new BizException(ErrorCodes.PROMPT_VERSION_NOT_FOUND, "Prompt version not found"));
        if (version.getStatus() == PromptVersionStatus.ARCHIVED || version.getStatus() == PromptVersionStatus.DEPRECATED) {
            throw new BizException(ErrorCodes.PROMPT_PUBLICATION_CONFLICT, "Archived or deprecated prompt version cannot be published");
        }
        version.setStatus(PromptVersionStatus.PUBLISHED);
        version.setPublishedAt(OffsetDateTime.now());
        PromptTemplateVersion saved = versionRepository.save(version);
        invalidateByStorageId(saved.getTemplateId());
        return saved;
    }

    @Override
    public PromptBinding upsertBinding(UpsertBindingCommand command) {
        validateBindingCommand(command);
        PromptTemplateId storageId = requireStorageId(command.templateKey());
        PromptTemplateVersion version = versionRepository.findById(command.versionId())
                .orElseThrow(() -> new BizException(ErrorCodes.PROMPT_VERSION_NOT_FOUND, "Prompt version not found"));
        if (!storageId.equals(version.getTemplateId())) {
            throw new BizException(ErrorCodes.PROMPT_PUBLICATION_CONFLICT, "Binding version does not belong to template");
        }
        if (version.getStatus() != PromptVersionStatus.PUBLISHED) {
            throw new BizException(ErrorCodes.PROMPT_PUBLICATION_CONFLICT, "Only published prompt versions can be bound");
        }
        PromptBinding binding = resolveBinding(command.bindingId());
        binding.setTemplateId(storageId);
        binding.setVersionId(version.getId());
        binding.setChatMode(command.chatMode());
        binding.setProviderPattern(command.providerPattern());
        binding.setModelPattern(command.modelPattern());
        binding.setLocale(command.locale());
        binding.setEnvironment(command.environment());
        binding.setFeatureFlag(command.featureFlag());
        binding.setPriority(command.priority() == null ? 0 : command.priority());
        binding.setRolloutPercentage(command.rolloutPercentage() == null ? 100 : command.rolloutPercentage());
        binding.setStatus(PromptBindingStatus.ENABLED);
        PromptBinding saved = bindingRepository.save(binding);
        cacheInvalidator.invalidateTemplate(command.templateKey());
        return saved;
    }

    @Override
    public PromptBinding disableBinding(String bindingId) {
        PromptBinding binding = bindingRepository.findById(requireText(bindingId, "bindingId"))
                .orElseThrow(() -> new BizException(ErrorCodes.PROMPT_BINDING_NOT_FOUND, "Prompt binding not found"));
        binding.setStatus(PromptBindingStatus.DISABLED);
        PromptBinding saved = bindingRepository.save(binding);
        invalidateByStorageId(saved.getTemplateId());
        return saved;
    }

    @Override
    public List<PromptRenderSnapshot> findSnapshotsByRunId(String runId) {
        return snapshotRepository.findByRunId(requireText(runId, "runId"));
    }

    private PromptTemplate requireTemplate(PromptTemplateId templateKey) {
        return templateRepository.findById(templateKey)
                .orElseThrow(() -> new BizException(ErrorCodes.PROMPT_TEMPLATE_NOT_FOUND, "Prompt template not found"));
    }

    private PromptTemplateId ensureStorageTemplate(PromptTemplateId templateKey, PromptTemplateType templateType) {
        return templateRepository.findStorageIdByTemplateKey(templateKey)
                .orElseGet(() -> {
                    templateRepository.save(new PromptTemplate(templateKey, templateType, null, "admin-created"));
                    return requireStorageId(templateKey);
                });
    }

    private PromptTemplateId requireStorageId(PromptTemplateId templateKey) {
        return templateRepository.findStorageIdByTemplateKey(templateKey)
                .orElseThrow(() -> new BizException(ErrorCodes.PROMPT_TEMPLATE_NOT_FOUND, "Prompt template storage identity not found"));
    }

    private PromptBinding resolveBinding(String bindingId) {
        if (!StringUtils.hasText(bindingId)) {
            return new PromptBinding();
        }
        return bindingRepository.findById(bindingId)
                .orElseThrow(() -> new BizException(ErrorCodes.PROMPT_BINDING_NOT_FOUND, "Prompt binding not found"));
    }

    private void invalidateByStorageId(PromptTemplateId storageId) {
        templateRepository.findTemplateKeyByStorageId(storageId).ifPresent(cacheInvalidator::invalidateTemplate);
    }

    private void validateCreateVersionCommand(CreateVersionCommand command) {
        if (command == null || command.templateKey() == null || command.templateType() == null) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "Prompt template key and type are required");
        }
        requireText(command.content(), "content");
    }

    private void validateBindingCommand(UpsertBindingCommand command) {
        if (command == null || command.templateKey() == null) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "Prompt template key is required");
        }
        requireText(command.versionId(), "versionId");
        if (command.rolloutPercentage() != null && (command.rolloutPercentage() < 0 || command.rolloutPercentage() > 100)) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "rolloutPercentage must be between 0 and 100");
        }
    }

    private String requireText(String value, String field) {
        if (!StringUtils.hasText(value)) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, field + " is required");
        }
        return value;
    }

    private Map<String, Object> nullToEmpty(Map<String, Object> value) {
        return value == null ? Map.of() : value;
    }
}
