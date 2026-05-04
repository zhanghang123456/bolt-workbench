package com.bolt.workbench.backend.modules.model.infrastructure.persistence.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.model.domain.ProviderConfigRecord;
import com.bolt.workbench.backend.modules.model.domain.ProviderConfigRepository;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.converter.ProviderConfigPersistenceConverter;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentProviderConfigPo;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.mapper.AgentProviderConfigMapper;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * ProviderConfig 仓储实现，封装配置表最小读写能力。
 */
@Repository
@RequiredArgsConstructor
public class MyBatisProviderConfigRepository implements ProviderConfigRepository {

    private final AgentProviderConfigMapper providerConfigMapper;
    private final ProviderConfigPersistenceConverter converter;
    private final IdGenerator idGenerator;
    private final DbTimeProvider dbTimeProvider;

    @Override
    public Optional<ProviderConfigRecord> findByProvider(String provider) {
        try {
            AgentProviderConfigPo po = providerConfigMapper.selectOneByMap(Map.of("provider", provider));
            return Optional.ofNullable(po).map(converter::toRecord);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load provider config", ex);
        }
    }

    @Override
    public ProviderConfigRecord save(ProviderConfigRecord configRecord) {
        try {
            OffsetDateTime now = dbTimeProvider.now();
            AgentProviderConfigPo existing = providerConfigMapper.selectOneByMap(Map.of("provider", configRecord.getProvider()));
            if (existing == null) {
                ProviderConfigRecord newRecord = ProviderConfigRecord.builder()
                        .id(configRecord.getId() == null ? idGenerator.nextId() : configRecord.getId())
                        .provider(configRecord.getProvider())
                        .baseUrl(configRecord.getBaseUrl())
                        .enabled(configRecord.getEnabled())
                        .source(configRecord.getSource())
                        .createdAt(configRecord.getCreatedAt() == null ? now : configRecord.getCreatedAt())
                        .updatedAt(now)
                        .metadata(configRecord.getMetadata())
                        .build();
                AgentProviderConfigPo po = converter.toPo(newRecord);
                providerConfigMapper.insert(po);
                return converter.toRecord(po);
            }

            existing.setBaseUrl(configRecord.getBaseUrl());
            existing.setEnabled(configRecord.getEnabled());
            existing.setSource(configRecord.getSource());
            existing.setUpdatedAt(now);
            existing.setMetadataJson(converter.toPo(configRecord).getMetadataJson());
            providerConfigMapper.update(existing);
            return converter.toRecord(existing);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to save provider config", ex);
        }
    }
}

