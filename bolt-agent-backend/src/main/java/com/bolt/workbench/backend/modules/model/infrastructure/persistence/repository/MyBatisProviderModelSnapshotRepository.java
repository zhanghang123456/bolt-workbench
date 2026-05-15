package com.bolt.workbench.backend.modules.model.infrastructure.persistence.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.domain.discovery.ProviderModelSnapshot;
import com.bolt.workbench.backend.modules.model.domain.discovery.ProviderModelSnapshotRepository;
import com.bolt.workbench.backend.modules.model.domain.discovery.ProviderModelSnapshotStatus;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCacheKey;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.converter.ProviderModelSnapshotPersistenceConverter;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentProviderModelCachePo;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.mapper.AgentProviderModelCacheMapper;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.table.AgentProviderModelCacheTableDef;
import com.mybatisflex.core.query.QueryWrapper;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * 基于 agent_provider_model_cache 的动态模型 PG snapshot 仓储实现。
 */
@Repository
@RequiredArgsConstructor
public class MyBatisProviderModelSnapshotRepository implements ProviderModelSnapshotRepository {

    private static final String CACHE_KEY_SEPARATOR = ":";

    private final AgentProviderModelCacheMapper mapper;
    private final ProviderModelSnapshotPersistenceConverter converter;
    private final IdGenerator idGenerator;
    private final DbTimeProvider dbTimeProvider;

    @Override
    public void saveSuccess(DynamicModelCacheKey cacheKey, CredentialSource credentialSource, List<ModelInfo> models) {
        if (!isLongTermSnapshotSource(credentialSource)) {
            return;
        }
        save(cacheKey, ProviderModelSnapshotStatus.SUCCESS, credentialSource, models, null, null);
    }

    @Override
    public void saveFailure(DynamicModelCacheKey cacheKey, CredentialSource credentialSource, String failureCode, String failureMessage) {
        if (!isLongTermSnapshotSource(credentialSource)) {
            return;
        }
        List<ModelInfo> lastSuccessModels = findLastSuccessful(cacheKey)
                .map(ProviderModelSnapshot::getModels)
                .orElse(List.of());
        save(cacheKey, ProviderModelSnapshotStatus.FAILED, credentialSource, lastSuccessModels, failureCode, failureMessage);
    }

    @Override
    public Optional<ProviderModelSnapshot> findLastSuccessful(DynamicModelCacheKey cacheKey) {
        try {
            return Optional.ofNullable(mapper.selectOneByQuery(QueryWrapper.create()
                            .from(AgentProviderModelCacheTableDef.TABLE)
                            .where(AgentProviderModelCacheTableDef.CACHE_KEY + " = ?", toSnapshotKey(cacheKey))
                            .orderBy(AgentProviderModelCacheTableDef.UPDATED_AT + " DESC")))
                    .map(converter::toSnapshot)
                    .filter(snapshot -> snapshot.getModels() != null && !snapshot.getModels().isEmpty());
        } catch (Exception exception) {
            throw new PersistenceInfrastructureException("Failed to load provider model snapshot", exception);
        }
    }

    private void save(
            DynamicModelCacheKey cacheKey,
            ProviderModelSnapshotStatus status,
            CredentialSource credentialSource,
            List<ModelInfo> models,
            String failureCode,
            String failureMessage) {
        try {
            OffsetDateTime now = dbTimeProvider.now();
            String snapshotKey = toSnapshotKey(cacheKey);
            AgentProviderModelCachePo existing = mapper.selectOneByQuery(QueryWrapper.create()
                    .from(AgentProviderModelCacheTableDef.TABLE)
                    .where(AgentProviderModelCacheTableDef.CACHE_KEY + " = ?", snapshotKey));
            ProviderModelSnapshot snapshot = ProviderModelSnapshot.builder()
                    .id(existing == null ? idGenerator.nextId() : existing.getId())
                    .provider(cacheKey.getProviderName())
                    .cacheKey(snapshotKey)
                    .status(status)
                    .models(models == null ? List.of() : models)
                    .credentialSource(credentialSource)
                    .failureCode(failureCode)
                    .failureMessage(failureMessage)
                    .expiresAt(null)
                    .createdAt(existing == null ? now : existing.getCreatedAt())
                    .updatedAt(now)
                    .build();
            AgentProviderModelCachePo po = converter.toPo(snapshot);
            if (existing == null) {
                mapper.insert(po);
            } else {
                mapper.update(po);
            }
        } catch (Exception exception) {
            throw new PersistenceInfrastructureException("Failed to save provider model snapshot", exception);
        }
    }

    private boolean isLongTermSnapshotSource(CredentialSource source) {
        return source == CredentialSource.SERVER_ENV
                || source == CredentialSource.PROFILE_REFERENCE
                || source == CredentialSource.PROVIDER_DEFAULT;
    }

    private String toSnapshotKey(DynamicModelCacheKey cacheKey) {
        return String.join(CACHE_KEY_SEPARATOR,
                cacheKey.getProviderName(),
                cacheKey.getProfileScopeHash(),
                cacheKey.getBaseUrlHash(),
                cacheKey.getCredentialHash());
    }
}
