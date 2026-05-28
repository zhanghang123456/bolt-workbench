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
 * 默认 Prompt resolution：项目内置模板是默认正常路径，显式配置后才走 DB binding/version。
 */
@Slf4j
@RequiredArgsConstructor
public class DefaultPromptResolutionService implements PromptResolutionService {

    private final PromptProperties promptProperties;
    private final PromptTemplateRepository databaseTemplateRepository;
    private final PromptTemplateRepository serverFallbackTemplateRepository;
    private final PromptBindingRepository bindingRepository;
    private final PromptTemplateVersionRepository versionRepository;
    private final PromptCache promptCache;
    private final PromptCacheKeyPolicy cacheKeyPolicy;
    private final PromptBindingMatcher bindingMatcher;
    private final PromptRolloutPolicy rolloutPolicy;
    private final PromptSpecificityScorer specificityScorer;

    /**
     * 仅 DB primary 读取 resolution cache，避免旧 DB 缓存绕过项目文件优先策略。
     */
    @Override
    public PromptResolutionResult resolve(PromptResolutionCommand command) {
        String cacheKey = cacheKeyPolicy.resolutionKey(command);
        if (promptProperties.getCache().isEnabled() && isDatabasePrimary()) {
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

    /**
     * 解析顺序默认是项目文件优先；只有 DATABASE_PRIMARY 显式配置才允许数据库覆盖项目模板。
     */
    private PromptResolutionResult resolveWithoutCache(PromptResolutionCommand command) {
        if (isDatabasePrimary()) {
            return tryResolveFromDatabase(command)
                    .orElseGet(() -> resolveFromServerTemplate(command, PromptResolutionSource.SERVER_FALLBACK));
        }
        Optional<PromptResolutionResult> projectFileResult = resolveProjectFileTemplate(command, PromptResolutionSource.PROJECT_FILE);
        if (projectFileResult.isPresent()) {
            return projectFileResult.get();
        }
        if (isDatabaseFallbackEnabled()) {
            Optional<PromptResolutionResult> databaseFallback = tryResolveFromDatabase(command);
            if (databaseFallback.isPresent()) {
                return databaseFallback.get();
            }
        }
        return resolveFromServerTemplate(command, PromptResolutionSource.SERVER_FALLBACK);
    }

    /**
     * 判断是否显式启用数据库主链路，避免 COMPOSITE 被误解释为 DB 优先。
     */
    private boolean isDatabasePrimary() {
        return promptProperties.getRepository().getPrimary() == PromptProperties.RepositoryMode.DATABASE_PRIMARY;
    }

    /**
     * 项目文件缺失时才允许数据库 fallback；COMPOSITE 兼容历史配置，DATABASE_PRIMARY 表示明确 DB fallback。
     */
    private boolean isDatabaseFallbackEnabled() {
        PromptProperties.RepositoryMode fallback = promptProperties.getRepository().getFallback();
        return fallback == PromptProperties.RepositoryMode.DATABASE_PRIMARY
                || fallback == PromptProperties.RepositoryMode.COMPOSITE;
    }

    /**
     * 数据库解析失败不能中断项目文件主链路，只记录 templateKey 和异常摘要。
     */
    private Optional<PromptResolutionResult> tryResolveFromDatabase(PromptResolutionCommand command) {
        try {
            return resolveFromDatabase(command);
        } catch (RuntimeException ex) {
            log.warn("Prompt resolution database path failed for templateKey={}: {}",
                    command.templateId().value(), ex.getMessage());
            return Optional.empty();
        }
    }

    /**
     * 基于 template、published version 与 enabled binding 解析数据库版本。
     */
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

    /**
     * binding 排序遵循 priority、specificity、versionNo 的稳定优先级。
     */
    private Comparator<PromptBinding> bindingComparator(Map<String, PromptTemplateVersion> versionsById) {
        return Comparator
                .comparingInt((PromptBinding binding) -> binding.getPriority() == null ? 0 : binding.getPriority())
                .thenComparingInt(specificityScorer::score)
                .thenComparingInt(binding -> {
                    PromptTemplateVersion version = versionsById.get(binding.getVersionId());
                    return version == null || version.getVersionNo() == null ? 0 : version.getVersionNo();
                });
    }

    /**
     * 用命中的 version 内容重建业务模板，source 标记为 DATABASE 供 snapshot/trace 使用。
     */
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

    /**
     * 服务端模板只来自项目内置模板；内置也缺失时才使用 emergency default。
     */
    private PromptResolutionResult resolveFromServerTemplate(
            PromptResolutionCommand command,
            PromptResolutionSource source
    ) {
        return resolveProjectFileTemplate(command, source)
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

    /**
     * 项目文件模板只从内存仓储读取，source 由调用方标记为主路径或 fallback 路径。
     */
    private Optional<PromptResolutionResult> resolveProjectFileTemplate(
            PromptResolutionCommand command,
            PromptResolutionSource source
    ) {
        return serverFallbackTemplateRepository.findById(command.templateId())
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
                        .source(source)
                        .build());
    }
}
