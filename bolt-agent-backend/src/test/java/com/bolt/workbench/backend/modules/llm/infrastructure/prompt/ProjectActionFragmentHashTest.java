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
 * Native ProjectAction Prompt hash 回归：build profile 通过 native tools 表达项目动作契约。
 */
class ProjectActionFragmentHashTest {

    private final PromptChecksumCalculator checksumCalculator = new PromptChecksumCalculator();
    private final PromptProperties properties = new PromptProperties();
    private final MyBatisPromptTemplateRepository templateRepository = mock(MyBatisPromptTemplateRepository.class);
    private final PromptTemplateVersionRepository versionRepository = mock(PromptTemplateVersionRepository.class);
    private final PromptBindingRepository bindingRepository = mock(PromptBindingRepository.class);

    /**
     * Snapshot 比对：native tools 模板写入版本时的 contentHash 必须等于 PromptChecksumCalculator.sha256(content)。
     */
    @Test
    void shouldPersistNativeToolsProfileChecksumViaPromptChecksumCalculator() {
        DatabasePromptTemplateBootstrapSeeder seeder = newSeeder();
        PromptTemplate nativeTools = findBuiltIn(PromptTemplates.CHAT_MAIN_SYSTEM_NATIVE_TOOLS_ID);
        when(templateRepository.existsByTemplateKey(any(PromptTemplateId.class))).thenReturn(false);
        when(templateRepository.findDatabaseIdByTemplateKey(nativeTools.getId())).thenReturn(Optional.of(9002L));
        // seeder.seedOne 取 version.getId() 写入 binding，故 mock save 时回填 id。
        when(versionRepository.save(any(PromptTemplateVersion.class))).thenAnswer(invocation -> {
            PromptTemplateVersion saved = invocation.getArgument(0);
            saved.setId("ver-" + saved.getTemplateId().value());
            return saved;
        });

        int inserted = seeder.seed(List.of(nativeTools));

        assertThat(inserted).isEqualTo(1);
        ArgumentCaptor<PromptTemplateVersion> versions = ArgumentCaptor.forClass(PromptTemplateVersion.class);
        verify(versionRepository, times(1)).save(versions.capture());
        assertThat(versions.getAllValues())
                .extracting(PromptTemplateVersion::getContentHash)
                .containsExactly(checksumCalculator.sha256(nativeTools.getContent()));
    }

    /**
     * 异常回退不阻断 stream：seed 写库抛 RuntimeException 时 seedIfConfigured 默认 best-effort 不外抛，
     * 且 Chat 主链路直接读取的 PromptTemplates fallback 仍返回 native profile 原文，不受 DB 失败影响。
     */
    @Test
    void shouldNotBreakStreamWhenNativeProfileHashPersistenceFails() {
        DatabasePromptTemplateBootstrapSeeder seeder = newSeeder();
        when(templateRepository.existsByTemplateKey(any(PromptTemplateId.class))).thenReturn(false);
        when(templateRepository.findDatabaseIdByTemplateKey(any(PromptTemplateId.class)))
                .thenReturn(Optional.of(9999L));
        when(versionRepository.save(any(PromptTemplateVersion.class)))
                .thenThrow(new IllegalStateException("db down"));

        assertThatCode(seeder::seedIfConfigured).doesNotThrowAnyException();

        // 即便 seed 抛错，Chat 主链路所用服务端 fallback 必须仍返回 native tools profile，stream 不被中断。
        assertThat(PromptTemplates.fallbackContent(PromptTemplates.CHAT_MAIN_SYSTEM_NATIVE_TOOLS_ID))
                .contains("project_write_file")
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
