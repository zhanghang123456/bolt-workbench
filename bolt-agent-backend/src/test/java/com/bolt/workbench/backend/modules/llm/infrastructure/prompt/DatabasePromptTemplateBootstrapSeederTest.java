package com.bolt.workbench.backend.modules.llm.infrastructure.prompt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.modules.llm.application.prompt.PromptProperties;
import com.bolt.workbench.backend.modules.llm.domain.PromptBinding;
import com.bolt.workbench.backend.modules.llm.domain.PromptBindingRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptBindingStatus;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersionRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptVersionStatus;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.repository.MyBatisPromptTemplateRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DatabasePromptTemplateBootstrapSeederTest {

    private static final PromptTemplate TEMPLATE = new PromptTemplate(
            PromptTemplateId.of("enhancer.system"),
            PromptTemplateType.SYSTEM,
            "hello name",
            PromptTemplates.IN_MEMORY_TEMPLATE_VERSION);

    private final PromptProperties properties = new PromptProperties();
    private final MyBatisPromptTemplateRepository templateRepository = org.mockito.Mockito.mock(MyBatisPromptTemplateRepository.class);
    private final PromptTemplateVersionRepository versionRepository = org.mockito.Mockito.mock(PromptTemplateVersionRepository.class);
    private final PromptBindingRepository bindingRepository = org.mockito.Mockito.mock(PromptBindingRepository.class);

    @Test
    void shouldSeedMissingTemplatesWithPublishedV1AndDefaultBinding() {
        DatabasePromptTemplateBootstrapSeeder seeder = newSeeder();
        when(templateRepository.existsByTemplateKey(TEMPLATE.getId())).thenReturn(false);
        when(templateRepository.findDatabaseIdByTemplateKey(TEMPLATE.getId())).thenReturn(Optional.of(1001L));
        when(versionRepository.findByTemplateId(PromptTemplateId.of("1001"))).thenReturn(List.of());
        when(bindingRepository.findByTemplateId(PromptTemplateId.of("1001"))).thenReturn(List.of());
        when(versionRepository.save(any(PromptTemplateVersion.class))).thenAnswer(invocation -> {
            PromptTemplateVersion version = invocation.getArgument(0);
            version.setId("2001");
            return version;
        });

        int inserted = seeder.seed(List.of(TEMPLATE));

        assertThat(inserted).isEqualTo(1);
        verify(templateRepository).save(any(PromptTemplate.class));
        verify(versionRepository).save(org.mockito.ArgumentMatchers.argThat(version ->
                version.getVersionNo() == 1
                        && "v1".equals(version.getVersionName())
                        && version.getStatus() == PromptVersionStatus.PUBLISHED
                        && version.getContentHash() != null));
        verify(bindingRepository).save(org.mockito.ArgumentMatchers.argThat(binding ->
                "1001".equals(binding.getTemplateId().value())
                        && "2001".equals(binding.getVersionId())
                        && binding.getRolloutPercentage() == 100));
    }

    @Test
    void shouldRepairExistingTemplateWithoutOverwritingTemplateOrVersion() {
        DatabasePromptTemplateBootstrapSeeder seeder = newSeeder();
        when(templateRepository.existsByTemplateKey(TEMPLATE.getId())).thenReturn(true);
        when(templateRepository.findDatabaseIdByTemplateKey(TEMPLATE.getId())).thenReturn(Optional.of(1001L));
        when(versionRepository.findByTemplateId(PromptTemplateId.of("1001"))).thenReturn(List.of(PromptTemplateVersion.builder()
                .id("2001")
                .templateId(PromptTemplateId.of("1001"))
                .versionNo(3)
                .content("custom")
                .status(PromptVersionStatus.PUBLISHED)
                .build()));
        when(bindingRepository.findByTemplateId(PromptTemplateId.of("1001"))).thenReturn(List.of());

        int changed = seeder.seed(List.of(TEMPLATE));

        assertThat(changed).isEqualTo(1);
        verify(templateRepository, never()).save(any(PromptTemplate.class));
        verify(versionRepository, never()).save(any(PromptTemplateVersion.class));
        verify(bindingRepository).save(org.mockito.ArgumentMatchers.argThat(binding ->
                "1001".equals(binding.getTemplateId().value())
                        && "2001".equals(binding.getVersionId())));
    }

    @Test
    void shouldLeaveExistingEnabledBindingUntouched() {
        DatabasePromptTemplateBootstrapSeeder seeder = newSeeder();
        when(templateRepository.existsByTemplateKey(TEMPLATE.getId())).thenReturn(true);
        when(templateRepository.findDatabaseIdByTemplateKey(TEMPLATE.getId())).thenReturn(Optional.of(1001L));
        when(versionRepository.findByTemplateId(PromptTemplateId.of("1001"))).thenReturn(List.of(PromptTemplateVersion.builder()
                .id("2001")
                .templateId(PromptTemplateId.of("1001"))
                .versionNo(1)
                .content("custom")
                .status(PromptVersionStatus.PUBLISHED)
                .build()));
        when(bindingRepository.findByTemplateId(PromptTemplateId.of("1001"))).thenReturn(List.of(PromptBinding.builder()
                .id("3001")
                .templateId(PromptTemplateId.of("1001"))
                .versionId("2001")
                .status(PromptBindingStatus.ENABLED)
                .build()));

        int changed = seeder.seed(List.of(TEMPLATE));

        assertThat(changed).isZero();
        verify(templateRepository, never()).save(any(PromptTemplate.class));
        verify(versionRepository, never()).save(any(PromptTemplateVersion.class));
        verify(bindingRepository, never()).save(any(PromptBinding.class));
    }

    @Test
    void shouldNotWriteWhenSeedDisabled() {
        properties.getBootstrap().setEnabled(true);
        properties.getBootstrap().setSeedOnEmpty(false);
        DatabasePromptTemplateBootstrapSeeder seeder = newSeeder();

        seeder.seedIfConfigured();

        verify(templateRepository, never()).existsByTemplateKey(any(PromptTemplateId.class));
        verify(templateRepository, never()).save(any(PromptTemplate.class));
    }

    @Test
    void shouldNotFailStartupByDefaultWhenDbSeedFails() {
        properties.getBootstrap().setEnabled(true);
        DatabasePromptTemplateBootstrapSeeder seeder = newSeeder();
        when(templateRepository.existsByTemplateKey(any(PromptTemplateId.class))).thenThrow(new IllegalStateException("db down"));

        seeder.seedIfConfigured();

        verify(versionRepository, never()).save(any(PromptTemplateVersion.class));
    }

    @Test
    void shouldFailStartupWhenStrictSeedFails() {
        properties.getBootstrap().setEnabled(true);
        properties.getBootstrap().setStrict(true);
        DatabasePromptTemplateBootstrapSeeder seeder = newSeeder();
        when(templateRepository.existsByTemplateKey(any(PromptTemplateId.class))).thenThrow(new IllegalStateException("db down"));

        assertThatThrownBy(seeder::seedIfConfigured)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("db down");
    }

    private DatabasePromptTemplateBootstrapSeeder newSeeder() {
        return new DatabasePromptTemplateBootstrapSeeder(
                properties,
                templateRepository,
                versionRepository,
                bindingRepository,
                new PromptChecksumCalculator());
    }
}
