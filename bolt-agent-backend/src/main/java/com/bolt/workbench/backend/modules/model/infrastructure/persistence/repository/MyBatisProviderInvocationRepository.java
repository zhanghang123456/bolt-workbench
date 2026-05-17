package com.bolt.workbench.backend.modules.model.infrastructure.persistence.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.model.domain.invocation.ProviderInvocation;
import com.bolt.workbench.backend.modules.model.domain.invocation.ProviderInvocationId;
import com.bolt.workbench.backend.modules.model.domain.invocation.ProviderInvocationRepository;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.converter.ProviderInvocationPersistenceConverter;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentProviderInvocationPo;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.mapper.AgentProviderInvocationMapper;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.table.AgentProviderInvocationTableDef;
import com.mybatisflex.core.query.QueryWrapper;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * Provider invocation 审计 MyBatis 仓储，封装 PO/Mapper/QueryWrapper 细节。
 */
@Repository
@RequiredArgsConstructor
public class MyBatisProviderInvocationRepository implements ProviderInvocationRepository {

    private final AgentProviderInvocationMapper mapper;
    private final ProviderInvocationPersistenceConverter converter;
    private final IdGenerator idGenerator;
    private final DbTimeProvider dbTimeProvider;

    @Override
    public ProviderInvocation save(ProviderInvocation invocation) {
        try {
            OffsetDateTime now = dbTimeProvider.now();
            ProviderInvocation safeInvocation = invocation.toBuilder()
                    .id(invocation.getId() == null ? ProviderInvocationId.of(idGenerator.nextId()) : invocation.getId())
                    .createdAt(invocation.getCreatedAt() == null ? now : invocation.getCreatedAt())
                    .build();
            AgentProviderInvocationPo po = converter.toPo(safeInvocation);
            mapper.insert(po);
            return safeInvocation;
        } catch (Exception exception) {
            throw new PersistenceInfrastructureException("Failed to save provider invocation", exception);
        }
    }

    @Override
    public Optional<ProviderInvocation> findById(ProviderInvocationId id) {
        if (id == null || id.getValue() == null) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(mapper.selectOneById(id.getValue()))
                    .map(converter::toDomain);
        } catch (Exception exception) {
            throw new PersistenceInfrastructureException("Failed to load provider invocation", exception);
        }
    }

    @Override
    public List<ProviderInvocation> findByTraceId(String traceId) {
        if (traceId == null || traceId.isBlank()) {
            return List.of();
        }
        try {
            return mapper.selectListByQuery(QueryWrapper.create()
                            .from(AgentProviderInvocationTableDef.TABLE)
                            .where(AgentProviderInvocationTableDef.TRACE_ID + " = ?", traceId)
                            .orderBy(AgentProviderInvocationTableDef.STARTED_AT + " ASC"))
                    .stream()
                    .map(converter::toDomain)
                    .toList();
        } catch (Exception exception) {
            throw new PersistenceInfrastructureException("Failed to load provider invocations by traceId", exception);
        }
    }
}
