package com.bolt.workbench.backend.modules.llm.application.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptBinding;
import com.bolt.workbench.backend.modules.llm.domain.PromptBindingRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptResolutionSource;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersionRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptVersionStatus;
import com.bolt.workbench.backend.modules.llm.infrastructure.cache.PromptCache;
import com.bolt.workbench.backend.modules.llm.infrastructure.cache.PromptCacheKeyPolicy;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;

/**
 * 默认 Prompt resolution：DB binding/version 优先，找不到或异常时回退内存模板。
 */
@Slf4j
@RequiredArgsConstructor
public class DefaultPromptResolutionService implements PromptResolutionService {

    private final PromptProperties promptProperties;
    private final PromptTemplateRepository databaseTemplateRepository;
    private final PromptTemplateRepository inMemoryTemplateRepository;
    private final PromptBindingRepository bindingRepository;
    private final PromptTemplateVersionRepository versionRepository;
    private final PromptCache promptCache;
    private final PromptCacheKeyPolicy cacheKeyPolicy;
    private final PromptBindingMatcher bindingMatcher;
    private final PromptRolloutPolicy rolloutPolicy;
    private final PromptSpecificityScorer specificityScorer;

    @Override
    public PromptResolutionResult resolve(PromptResolutionCommand command) {
        String cacheKey = cacheKeyPolicy.resolutionKey(command);
        if (promptProperties.getCache().isEnabled()) {
            Optional<PromptResolutionResult> cached = promptCache.get(cacheKey);
            if (cached.isPresent()) {
                PromptResolutionResult hit = cached.get();
                return PromptResolutionResult.builder()
                        .template(hit.template())
                        .version(hit.version())
                        .binding(hit.binding())
                        .source(PromptResolutionSource.CACHE)
                        .build();
            }
        }
        PromptResolutionResult resolved = resolveWithoutCache(command);
        if (promptProperties.getCache().isEnabled()
                && resolved.source() == PromptResolutionSource.DATABASE) {
            promptCache.put(cacheKey, resolved, promptProperties.getCache().getLocalTtl());
        }
        return resolved;
    }

    private PromptResolutionResult resolveWithoutCache(PromptResolutionCommand command) {
        try {
            Optional<PromptResolutionResult> databaseResult = resolveFromDatabase(command);
            if (databaseResult.isPresent()) {
                return databaseResult.get();
            }
        } catch (RuntimeException ex) {
            log.warn("Prompt resolution database path failed for templateKey={}: {}",
                    command.templateId().value(), ex.getMessage());
        }
        return resolveFromFallback(command);
    }

    private Optional<PromptResolutionResult> resolveFromDatabase(PromptResolutionCommand command) {
        Optional<PromptTemplate> template = databaseTemplateRepository.findById(command.templateId());
        Optional<PromptTemplateId> storageId = databaseTemplateRepository.findStorageIdByTemplateKey(command.templateId());
        if (template.isEmpty() || storageId.isEmpty()) {
            return Optional.empty();
        }
        List<PromptTemplateVersion> versions = versionRepository.findByTemplateId(storageId.get()).stream()
                .filter(version -> version.getStatus() == PromptVersionStatus.PUBLISHED
                        || (promptProperties.getResolution().isAllowDraft()
                        && version.getStatus() == PromptVersionStatus.DRAFT
                        && !"prod".equalsIgnoreCase(promptProperties.getResolution().getEnvironment())))
                .filter(version -> StringUtils.hasText(version.getContent()))
                .toList();
        Map<String, PromptTemplateVersion> versionsById = versions.stream()
                .filter(version -> StringUtils.hasText(version.getId()))
                .collect(Collectors.toMap(PromptTemplateVersion::getId, Function.identity(), (left, right) -> left));
        return bindingRepository.findByTemplateId(storageId.get()).stream()
                .filter(binding -> bindingMatcher.matches(binding, command))
                .filter(binding -> rolloutPolicy.matches(binding, command))
                .filter(binding -> versionsById.containsKey(binding.getVersionId()))
                .max(bindingComparator(versionsById))
                .map(binding -> toDatabaseResult(command, template.get(), binding, versionsById.get(binding.getVersionId())));
    }

    private Comparator<PromptBinding> bindingComparator(Map<String, PromptTemplateVersion> versionsById) {
        return Comparator
                .comparingInt((PromptBinding binding) -> binding.getPriority() == null ? 0 : binding.getPriority())
                .thenComparingInt(specificityScorer::score)
                .thenComparingInt(binding -> {
                    PromptTemplateVersion version = versionsById.get(binding.getVersionId());
                    return version == null || version.getVersionNo() == null ? 0 : version.getVersionNo();
                });
    }

    private PromptResolutionResult toDatabaseResult(
            PromptResolutionCommand command,
            PromptTemplate template,
            PromptBinding binding,
            PromptTemplateVersion version
    ) {
        PromptTemplate resolvedTemplate = new PromptTemplate(
                command.templateId(),
                command.templateType() == null ? template.getType() : command.templateType(),
                version.getContent(),
                version.getVersionName());
        return PromptResolutionResult.builder()
                .template(resolvedTemplate)
                .version(version)
                .binding(binding)
                .source(PromptResolutionSource.DATABASE)
                .build();
    }

    private PromptResolutionResult resolveFromFallback(PromptResolutionCommand command) {
        return inMemoryTemplateRepository.findById(command.templateId())
                .map(template -> PromptResolutionResult.builder()
                        .template(template)
                        .version(PromptTemplateVersion.builder()
                                .id(template.getVersion())
                                .templateId(command.templateId())
                                .versionName(template.getVersion())
                                .versionNo(0)
                                .content(template.getContent())
                                .status(PromptVersionStatus.PUBLISHED)
                                .build())
                        .source(PromptResolutionSource.IN_MEMORY_FALLBACK)
                        .build())
                .orElseGet(() -> PromptResolutionResult.builder()
                        .template(new PromptTemplate(
                                command.templateId(),
                                command.templateType(),
                                "You are a helpful AI assistant. Respond to the user request as accurately as possible.",
                                "emergency-default"))
                        .version(PromptTemplateVersion.builder()
                                .id("emergency-default")
                                .templateId(command.templateId())
                                .versionName("emergency-default")
                                .versionNo(0)
                                .content("You are a helpful AI assistant. Respond to the user request as accurately as possible.")
                                .status(PromptVersionStatus.PUBLISHED)
                                .build())
                        .source(PromptResolutionSource.EMERGENCY_DEFAULT)
                        .build());
    }
}
