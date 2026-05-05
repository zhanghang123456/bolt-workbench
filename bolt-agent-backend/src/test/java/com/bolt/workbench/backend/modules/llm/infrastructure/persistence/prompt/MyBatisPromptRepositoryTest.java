package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.modules.llm.domain.PromptBinding;
import com.bolt.workbench.backend.modules.llm.domain.PromptBindingStatus;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderSnapshot;
import com.bolt.workbench.backend.modules.llm.domain.PromptRendererType;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import com.bolt.workbench.backend.modules.llm.domain.PromptVersionStatus;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.converter.PromptBindingPersistenceConverter;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.converter.PromptRenderSnapshotPersistenceConverter;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.converter.PromptTemplatePersistenceConverter;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.converter.PromptTemplateVersionPersistenceConverter;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptBindingPo;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptRenderSnapshotPo;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptTemplatePo;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptTemplateVersionPo;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.mapper.PromptBindingMapper;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.mapper.PromptRenderSnapshotMapper;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.mapper.PromptTemplateMapper;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.mapper.PromptTemplateVersionMapper;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.repository.MyBatisPromptBindingRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.repository.MyBatisPromptRenderSnapshotRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.repository.MyBatisPromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.repository.MyBatisPromptTemplateVersionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mybatisflex.core.query.QueryWrapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MyBatisPromptRepositoryTest {

    private final IdGenerator idGenerator = () -> 9001L;
    private final JsonColumnMapper jsonColumnMapper = new JsonColumnMapper(new ObjectMapper());

    @Test
    void shouldSaveAndQueryTemplate() {
        PromptTemplateMapper templateMapper = org.mockito.Mockito.mock(PromptTemplateMapper.class);
        PromptTemplateVersionMapper versionMapper = org.mockito.Mockito.mock(PromptTemplateVersionMapper.class);
        MyBatisPromptTemplateRepository repository = new MyBatisPromptTemplateRepository(
                templateMapper,
                versionMapper,
                new PromptTemplatePersistenceConverter(jsonColumnMapper),
                idGenerator);
        when(templateMapper.selectOneByMap(Map.of("template_key", "chat.main.system"))).thenReturn(null);
        PromptTemplatePo templatePo = PromptTemplatePo.builder()
                .id(9001L)
                .templateKey("chat.main.system")
                .templateType(PromptTemplateType.CHAT_SYSTEM.name())
                .status("ACTIVE")
                .build();
        PromptTemplateVersionPo versionPo = PromptTemplateVersionPo.builder()
                .id(9002L)
                .templateId(9001L)
                .versionName("v1")
                .content("system prompt")
                .status(PromptVersionStatus.PUBLISHED.name())
                .build();
        when(templateMapper.selectOneByMap(Map.of("template_key", "chat.main.system", "status", "ACTIVE")))
                .thenReturn(templatePo);
        when(versionMapper.selectOneByQuery(any(QueryWrapper.class))).thenReturn(versionPo);

        PromptTemplate saved = repository.save(new PromptTemplate(
                PromptTemplateId.of("chat.main.system"),
                PromptTemplateType.CHAT_SYSTEM,
                "system prompt",
                "v1"));
        PromptTemplate loaded = repository.findById(PromptTemplateId.of("chat.main.system")).orElseThrow();

        assertEquals("chat.main.system", saved.getId().value());
        assertEquals("system prompt", loaded.getContent());
        assertEquals("v1", loaded.getVersion());
        verify(templateMapper).insert(any(PromptTemplatePo.class));
    }

    @Test
    void shouldSaveAndQueryVersionWithJsonFields() {
        PromptTemplateVersionMapper mapper = org.mockito.Mockito.mock(PromptTemplateVersionMapper.class);
        MyBatisPromptTemplateVersionRepository repository = new MyBatisPromptTemplateVersionRepository(
                mapper,
                new PromptTemplateVersionPersistenceConverter(jsonColumnMapper),
                idGenerator);
        when(mapper.selectOneById(9001L)).thenReturn(null);
        PromptTemplateVersionPo po = PromptTemplateVersionPo.builder()
                .id(9001L)
                .templateId(1001L)
                .versionNo(1)
                .versionName("v1")
                .content("hello")
                .rendererType(PromptRendererType.SIMPLE_PLACEHOLDER.name())
                .variableSchema("{\"name\":{\"required\":true}}")
                .status(PromptVersionStatus.PUBLISHED.name())
                .build();
        when(mapper.selectOneById(9001L)).thenReturn(null, po);
        when(mapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of(po));

        PromptTemplateVersion saved = repository.save(PromptTemplateVersion.builder()
                .templateId(PromptTemplateId.of("1001"))
                .versionNo(1)
                .versionName("v1")
                .content("hello")
                .rendererType(PromptRendererType.SIMPLE_PLACEHOLDER)
                .variableSchema(Map.of("name", Map.of("required", true)))
                .status(PromptVersionStatus.PUBLISHED)
                .build());
        PromptTemplateVersion loaded = repository.findById("9001").orElseThrow();
        List<PromptTemplateVersion> byTemplate = repository.findByTemplateId(PromptTemplateId.of("1001"));

        assertEquals("9001", saved.getId());
        assertTrue(loaded.getVariableSchema().containsKey("name"));
        assertEquals(1, byTemplate.size());
        verify(mapper).insert(any(PromptTemplateVersionPo.class));
    }

    @Test
    void shouldSaveAndQueryBinding() {
        PromptBindingMapper mapper = org.mockito.Mockito.mock(PromptBindingMapper.class);
        MyBatisPromptBindingRepository repository = new MyBatisPromptBindingRepository(
                mapper,
                new PromptBindingPersistenceConverter(),
                idGenerator);
        PromptBindingPo po = PromptBindingPo.builder()
                .id(9001L)
                .templateId(1001L)
                .versionId(2001L)
                .chatMode("build")
                .status(PromptBindingStatus.ENABLED.name())
                .build();
        when(mapper.selectOneById(9001L)).thenReturn(null, po);
        when(mapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of(po));

        PromptBinding saved = repository.save(PromptBinding.builder()
                .templateId(PromptTemplateId.of("1001"))
                .versionId("2001")
                .chatMode("build")
                .status(PromptBindingStatus.ENABLED)
                .build());
        PromptBinding loaded = repository.findById("9001").orElseThrow();
        List<PromptBinding> byTemplate = repository.findByTemplateId(PromptTemplateId.of("1001"));

        assertEquals("9001", saved.getId());
        assertEquals(PromptBindingStatus.ENABLED, loaded.getStatus());
        assertEquals(1, byTemplate.size());
        verify(mapper).insert(any(PromptBindingPo.class));
    }

    @Test
    void shouldSaveAndQuerySnapshotByRunId() {
        PromptRenderSnapshotMapper mapper = org.mockito.Mockito.mock(PromptRenderSnapshotMapper.class);
        MyBatisPromptRenderSnapshotRepository repository = new MyBatisPromptRenderSnapshotRepository(
                mapper,
                new PromptRenderSnapshotPersistenceConverter(jsonColumnMapper),
                idGenerator);
        PromptRenderSnapshotPo po = PromptRenderSnapshotPo.builder()
                .id(9001L)
                .runId("run-1")
                .templateKey("chat.main.system")
                .templateType(PromptTemplateType.CHAT_SYSTEM.name())
                .templateId(1001L)
                .versionId(2001L)
                .variablesJson("{\"safe\":\"value\"}")
                .build();
        when(mapper.selectOneById(9001L)).thenReturn(null, po);
        when(mapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of(po));

        PromptRenderSnapshot saved = repository.save(PromptRenderSnapshot.builder()
                .runId("run-1")
                .templateKey("chat.main.system")
                .templateType(PromptTemplateType.CHAT_SYSTEM)
                .templateId(PromptTemplateId.of("1001"))
                .versionId("2001")
                .variablesJson(Map.of("safe", "value"))
                .build());
        PromptRenderSnapshot loaded = repository.findById("9001").orElseThrow();
        List<PromptRenderSnapshot> byRun = repository.findByRunId("run-1");

        assertEquals("9001", saved.getId());
        assertEquals("value", loaded.getVariablesJson().get("safe"));
        assertEquals(1, byRun.size());
        verify(mapper).insert(any(PromptRenderSnapshotPo.class));
    }

    @Test
    void shouldWrapDatabaseExceptionWithoutSqlDetail() {
        PromptRenderSnapshotMapper mapper = org.mockito.Mockito.mock(PromptRenderSnapshotMapper.class);
        MyBatisPromptRenderSnapshotRepository repository = new MyBatisPromptRenderSnapshotRepository(
                mapper,
                new PromptRenderSnapshotPersistenceConverter(jsonColumnMapper),
                idGenerator);
        when(mapper.selectOneById(9001L)).thenThrow(new IllegalStateException("SQL syntax near secret_table"));

        PersistenceInfrastructureException ex = assertThrows(
                PersistenceInfrastructureException.class,
                () -> repository.findById("9001"));

        assertEquals("Failed to load prompt render snapshot", ex.getMessage());
    }
}
