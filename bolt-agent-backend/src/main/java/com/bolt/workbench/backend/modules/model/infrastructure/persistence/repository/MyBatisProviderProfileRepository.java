package com.bolt.workbench.backend.modules.model.infrastructure.persistence.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderConfigScope;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfileId;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfileRepository;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.converter.ProviderProfilePersistenceConverter;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentProviderProfileCredentialPo;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentProviderProfilePo;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.mapper.AgentProviderProfileCredentialMapper;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.mapper.AgentProviderProfileMapper;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.table.AgentProviderProfileCredentialTableDef;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.table.AgentProviderProfileTableDef;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.ProviderNameAliases;
import com.mybatisflex.core.query.QueryWrapper;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * ProviderProfile 仓储实现，负责 profile 主表与默认 credential 关联表的读写封装。
 */
@Repository
@RequiredArgsConstructor
public class MyBatisProviderProfileRepository implements ProviderProfileRepository {

    private final AgentProviderProfileMapper providerProfileMapper;
    private final AgentProviderProfileCredentialMapper profileCredentialMapper;
    private final ProviderProfilePersistenceConverter converter;
    private final IdGenerator idGenerator;
    private final DbTimeProvider dbTimeProvider;

    @Override
    public ProviderProfile save(ProviderProfile profile) {
        try {
            OffsetDateTime now = dbTimeProvider.now();
            ProviderProfile normalizedProfile = normalizeProfile(profile);
            AgentProviderProfilePo existing = providerProfileMapper.selectOneByQuery(activeProfileKeyQuery(
                    normalizedProfile.getScope(),
                    normalizedProfile.getScopeTargetId(),
                    normalizedProfile.getProvider(),
                    normalizedProfile.getProfileName()));
            AgentProviderProfilePo savedProfilePo = upsertProfile(normalizedProfile, existing, now);
            AgentProviderProfileCredentialPo savedCredentialPo = syncDefaultCredential(savedProfilePo, normalizedProfile, now);
            return converter.toDomain(savedProfilePo, savedCredentialPo);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to save provider profile", ex);
        }
    }

    @Override
    public Optional<ProviderProfile> findActiveByProfileId(ProviderProfileId profileId) {
        try {
            return Optional.ofNullable(providerProfileMapper.selectOneByQuery(activeProfileIdQuery(
                            profileId == null ? null : profileId.getValue())))
                    .filter(po -> Boolean.TRUE.equals(po.getEnabled()))
                    .map(this::toDomain);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load provider profile by profileId", ex);
        }
    }

    @Override
    public List<ProviderProfile> findActiveByScopeAndProvider(
            ProviderConfigScope scope,
            String scopeTargetId,
            String provider) {
        try {
            return providerProfileMapper.selectListByQuery(activeScopeQuery(
                            scope,
                            normalizeScopeTargetId(scope, scopeTargetId),
                            ProviderNameAliases.canonicalize(provider))).stream()
                    .filter(po -> Boolean.TRUE.equals(po.getEnabled()))
                    .map(this::toDomain)
                    .toList();
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load provider profiles by scope", ex);
        }
    }

    /**
     * 统一规范化 provider、scopeId 与 profileId，避免查询条件与库存值漂移。
     */
    private ProviderProfile normalizeProfile(ProviderProfile profile) {
        return profile.toBuilder()
                .profileId(resolveProfileId(profile))
                .profileName(normalizeProfileName(profile.getProfileName()))
                .provider(ProviderNameAliases.canonicalize(profile.getProvider()))
                .scopeTargetId(normalizeScopeTargetId(profile.getScope(), profile.getScopeTargetId()))
                .build();
    }

    /**
     * profile 未显式传入 profileId 时，按 scope/provider/profileName 派生稳定键值。
     */
    private ProviderProfileId resolveProfileId(ProviderProfile profile) {
        if (profile.getProfileId() != null && profile.getProfileId().getValue() != null
                && !profile.getProfileId().getValue().isBlank()) {
            return profile.getProfileId();
        }
        String scope = profile.getScope() == null ? "system" : profile.getScope().name().toLowerCase();
        String scopeTargetId = normalizeScopeTargetId(profile.getScope(), profile.getScopeTargetId());
        String profileName = normalizeProfileName(profile.getProfileName());
        StringBuilder builder = new StringBuilder(scope);
        if (scopeTargetId != null && !scopeTargetId.isBlank()) {
            builder.append('-').append(scopeTargetId);
        }
        builder.append('-').append(ProviderNameAliases.canonicalize(profile.getProvider()));
        builder.append('-').append(profileName);
        return ProviderProfileId.of(builder.toString());
    }

    /**
     * 保存或更新 profile 主表，并保留既有创建时间与主键。
     */
    private AgentProviderProfilePo upsertProfile(
            ProviderProfile profile,
            AgentProviderProfilePo existing,
            OffsetDateTime now) {
        AgentProviderProfilePo po = converter.toProfilePo(
                profile,
                existing == null ? idGenerator.nextId() : existing.getId(),
                existing == null ? now : existing.getCreatedAt(),
                now,
                existing == null ? null : existing.getDeletedAt());
        if (existing == null) {
            providerProfileMapper.insert(po);
            return po;
        }
        providerProfileMapper.update(po);
        return po;
    }

    /**
     * 同步默认 credential 引用；当业务未提供引用时，只软删除已有默认关联。
     */
    private AgentProviderProfileCredentialPo syncDefaultCredential(
            AgentProviderProfilePo profilePo,
            ProviderProfile profile,
            OffsetDateTime now) {
        AgentProviderProfileCredentialPo existing = profileCredentialMapper.selectOneByQuery(defaultCredentialQuery(profilePo.getId()));
        if (profile.getCredentialRef() == null) {
            if (existing == null) {
                return null;
            }
            existing.setDeletedAt(now);
            existing.setUpdatedAt(now);
            profileCredentialMapper.update(existing);
            return null;
        }
        AgentProviderProfileCredentialPo credentialPo = converter.toCredentialPo(
                existing == null ? idGenerator.nextId() : existing.getId(),
                profilePo.getId(),
                profile.getCredentialRef(),
                existing == null ? now : existing.getCreatedAt(),
                now,
                null);
        if (existing == null) {
            profileCredentialMapper.insert(credentialPo);
        } else {
            profileCredentialMapper.update(credentialPo);
        }
        return credentialPo;
    }

    /**
     * 聚合 profile 主表与默认 credential 关联，保持仓储对上只返回领域对象。
     */
    private ProviderProfile toDomain(AgentProviderProfilePo profilePo) {
        return converter.toDomain(
                profilePo,
                profileCredentialMapper.selectOneByQuery(defaultCredentialQuery(profilePo.getId())));
    }

    /**
     * 构造 scope 查询，只返回 enabled 且未软删除的候选 profile。
     */
    private QueryWrapper activeScopeQuery(
            ProviderConfigScope scope,
            String scopeTargetId,
            String provider) {
        QueryWrapper query = QueryWrapper.create()
                .from(AgentProviderProfileTableDef.TABLE)
                .where(AgentProviderProfileTableDef.SCOPE + " = ?", scope == null ? null : scope.name())
                .and(AgentProviderProfileTableDef.PROVIDER + " = ?", provider)
                .and(AgentProviderProfileTableDef.ENABLED + " = ?", true)
                .and(AgentProviderProfileTableDef.DELETED_AT + " IS NULL");
        if (scope == ProviderConfigScope.SYSTEM) {
            query.and(AgentProviderProfileTableDef.SCOPE_TARGET_ID + " IS NULL");
        } else {
            query.and(AgentProviderProfileTableDef.SCOPE_TARGET_ID + " = ?", scopeTargetId);
        }
        return query.orderBy(AgentProviderProfileTableDef.PROFILE_NAME + " ASC, " + AgentProviderProfileTableDef.CREATED_AT + " ASC");
    }

    /**
     * 按业务唯一键查询活动 profile，供 save 做 upsert 判定。
     */
    private QueryWrapper activeProfileKeyQuery(
            ProviderConfigScope scope,
            String scopeTargetId,
            String provider,
            String profileName) {
        QueryWrapper query = QueryWrapper.create()
                .from(AgentProviderProfileTableDef.TABLE)
                .where(AgentProviderProfileTableDef.SCOPE + " = ?", scope == null ? null : scope.name())
                .and(AgentProviderProfileTableDef.PROVIDER + " = ?", provider)
                .and(AgentProviderProfileTableDef.PROFILE_NAME + " = ?", profileName)
                .and(AgentProviderProfileTableDef.DELETED_AT + " IS NULL");
        if (scope == ProviderConfigScope.SYSTEM) {
            query.and(AgentProviderProfileTableDef.SCOPE_TARGET_ID + " IS NULL");
        } else {
            query.and(AgentProviderProfileTableDef.SCOPE_TARGET_ID + " = ?", scopeTargetId);
        }
        return query;
    }

    /**
     * 按稳定 profileId 查询活动记录，方便后续 resolver 或管理接口复用。
     */
    private QueryWrapper activeProfileIdQuery(String profileId) {
        return QueryWrapper.create()
                .from(AgentProviderProfileTableDef.TABLE)
                .where(AgentProviderProfileTableDef.PROFILE_KEY + " = ?", profileId)
                .and(AgentProviderProfileTableDef.DELETED_AT + " IS NULL");
    }

    /**
     * 只查询未删除且标记为默认的 credential 引用，避免把非默认关联混入解析结果。
     */
    private QueryWrapper defaultCredentialQuery(Long profileDbId) {
        return QueryWrapper.create()
                .from(AgentProviderProfileCredentialTableDef.TABLE)
                .where(AgentProviderProfileCredentialTableDef.PROFILE_ID + " = ?", profileDbId)
                .and(AgentProviderProfileCredentialTableDef.IS_DEFAULT + " = ?", true)
                .and(AgentProviderProfileCredentialTableDef.DELETED_AT + " IS NULL");
    }

    /**
     * system scope 不持有 targetId，其余作用域统一裁剪空白，避免同值不同形查询。
     */
    private String normalizeScopeTargetId(ProviderConfigScope scope, String scopeTargetId) {
        if (scope == ProviderConfigScope.SYSTEM) {
            return null;
        }
        if (scopeTargetId == null || scopeTargetId.isBlank()) {
            return null;
        }
        return scopeTargetId.trim();
    }

    /**
     * profileName 统一回退到 default，避免同一 provider 因空值与默认值产生重复记录。
     */
    private String normalizeProfileName(String profileName) {
        if (profileName == null || profileName.isBlank()) {
            return "default";
        }
        return profileName.trim();
    }
}
