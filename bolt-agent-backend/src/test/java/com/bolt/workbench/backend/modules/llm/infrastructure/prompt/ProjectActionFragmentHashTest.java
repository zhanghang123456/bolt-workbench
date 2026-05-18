package com.bolt.workbench.backend.modules.llm.infrastructure.prompt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.modules.llm.application.prompt.PromptProperties;
import com.bolt.workbench.backend.modules.llm.domain.PromptBindingRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersionRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.repository.MyBatisPromptTemplateRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * T06 第四阶段 focused tests：验证 ProjectAction v1 / Repair 增量段进入 prompt hash 落库链路，
 * 且 seed 阶段异常不阻断 Chat 主链路（PromptTemplates 静态访问器仍返回完整原文）。
 */
class ProjectActionFragmentHashTest {

    private final PromptChecksumCalculator checksumCalculator = new PromptChecksumCalculator();
    private final PromptProperties properties = new PromptProperties();
    private final MyBatisPromptTemplateRepository templateRepository = mock(MyBatisPromptTemplateRepository.class);
    private final PromptTemplateVersionRepository versionRepository = mock(PromptTemplateVersionRepository.class);
    private final PromptBindingRepository bindingRepository = mock(PromptBindingRepository.class);

    /**
     * Snapshot 比对：两段增量模板写入版本时的 contentHash 必须等于 PromptChecksumCalculator.sha256(content)，
     * 与主 render/publication 链路同算法、同字节，证明已纳入统一 prompt hash 链路。
     */
    @Test
    void shouldPersistBothProjectActionFragmentChecksumsViaPromptChecksumCalculator() {
        DatabasePromptTemplateBootstrapSeeder seeder = newSeeder();
        PromptTemplate v1 = findBuiltIn(PromptTemplates.PROJECT_ACTION_V1_FRAGMENT_ID);
        PromptTemplate repair = findBuiltIn(PromptTemplates.PROJECT_ACTION_REPAIR_FRAGMENT_ID);
        when(templateRepository.existsByTemplateKey(any(PromptTemplateId.class))).thenReturn(false);
        when(templateRepository.findDatabaseIdByTemplateKey(v1.getId())).thenReturn(Optional.of(9001L));
        when(templateRepository.findDatabaseIdByTemplateKey(repair.getId())).thenReturn(Optional.of(9002L));
        // seeder.seedOne 取 version.getId() 写入 binding，故 mock save 时回填 id。
        when(versionRepository.save(any(PromptTemplateVersion.class))).thenAnswer(invocation -> {
            PromptTemplateVersion saved = invocation.getArgument(0);
            saved.setId("ver-" + saved.getTemplateId().value());
            return saved;
        });

        int inserted = seeder.seed(List.of(v1, repair));

        assertThat(inserted).isEqualTo(2);
        ArgumentCaptor<PromptTemplateVersion> versions = ArgumentCaptor.forClass(PromptTemplateVersion.class);
        verify(versionRepository, times(2)).save(versions.capture());
        assertThat(versions.getAllValues())
                .extracting(PromptTemplateVersion::getContentHash)
                .containsExactly(
                        checksumCalculator.sha256(v1.getContent()),
                        checksumCalculator.sha256(repair.getContent()));
    }

    /**
     * 异常回退不阻断 stream：seed 写库抛 RuntimeException 时 seedIfConfigured 默认 best-effort 不外抛，
     * 且 Chat 主链路直接读取的 PromptTemplates 静态访问器仍返回完整两段原文，不受 DB 失败影响。
     */
    @Test
    void shouldNotBreakStreamWhenFragmentHashPersistenceFails() {
        DatabasePromptTemplateBootstrapSeeder seeder = newSeeder();
        when(templateRepository.existsByTemplateKey(any(PromptTemplateId.class))).thenReturn(false);
        when(templateRepository.findDatabaseIdByTemplateKey(any(PromptTemplateId.class)))
                .thenReturn(Optional.of(9999L));
        when(versionRepository.save(any(PromptTemplateVersion.class)))
                .thenThrow(new IllegalStateException("db down"));

        assertThatCode(seeder::seedIfConfigured).doesNotThrowAnyException();

        // 即便 seed 抛错，Chat 主链路所用静态访问器必须仍返回完整两段原文，stream 不被中断。
        assertThat(PromptTemplates.projectActionV1Fragment())
                .contains("ProjectAction v1")
                .isNotEmpty();
        assertThat(PromptTemplates.projectActionRepairFragment())
                .contains("Repair")
                .isNotEmpty();
    }

    private PromptTemplate findBuiltIn(PromptTemplateId id) {
        return PromptTemplates.builtIns().stream()
                .filter(t -> t.getId().value().equals(id.value()))
                .findFirst()
                .orElseThrow();
    }

    private DatabasePromptTemplateBootstrapSeeder newSeeder() {
        return new DatabasePromptTemplateBootstrapSeeder(
                properties,
                templateRepository,
                versionRepository,
                bindingRepository,
                checksumCalculator);
    }
}
