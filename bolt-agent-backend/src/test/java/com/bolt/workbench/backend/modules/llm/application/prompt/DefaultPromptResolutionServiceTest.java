package com.bolt.workbench.backend.modules.llm.application.prompt;

import static org.assertj.core.api.Assertions.assertThat;

import com.bolt.workbench.backend.modules.llm.domain.PromptBinding;
import com.bolt.workbench.backend.modules.llm.domain.PromptBindingRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptBindingStatus;
import com.bolt.workbench.backend.modules.llm.domain.PromptResolutionSource;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersionRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptVersionStatus;
import com.bolt.workbench.backend.modules.llm.infrastructure.cache.LocalPromptCache;
import com.bolt.workbench.backend.modules.llm.infrastructure.cache.PromptCacheKeyPolicy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DefaultPromptResolutionServiceTest {

    private static final PromptTemplateId TEMPLATE_KEY = PromptTemplateId.of("llm.prompt-enhancer");
    private static final PromptTemplateId TEMPLATE_DB_ID = PromptTemplateId.of("1001");

    private final PromptProperties properties = databasePrimaryProperties();
    private final FakeTemplateRepository dbTemplates = new FakeTemplateRepository(true);
    private final FakeTemplateRepository memoryTemplates = new FakeTemplateRepository(false);
    private final FakeBindingRepository bindings = new FakeBindingRepository();
    private final FakeVersionRepository versions = new FakeVersionRepository();
    private final LocalPromptCache cache = new LocalPromptCache();
    private final PromptCacheKeyPolicy cacheKeyPolicy = new PromptCacheKeyPolicy();
    private final DefaultPromptResolutionService service = new DefaultPromptResolutionService(
            properties,
            dbTemplates,
            memoryTemplates,
            bindings,
            versions,
            cache,
            cacheKeyPolicy,
            new PromptBindingMatcher(),
            new PromptRolloutPolicy(),
            new PromptSpecificityScorer());

    @Test
    void shouldResolveProjectFileTemplateByDefault() {
        PromptProperties defaultProperties = new PromptProperties();
        FakeTemplateRepository unusedDbTemplates = new FakeTemplateRepository(true);
        FakeTemplateRepository projectFileTemplates = new FakeTemplateRepository(false);
        projectFileTemplates.present = true;
        projectFileTemplates.template = new PromptTemplate(
                TEMPLATE_KEY,
                PromptTemplateType.PROMPT_ENHANCER,
                "project-file-content",
                "in-memory-current");
        DefaultPromptResolutionService defaultService = new DefaultPromptResolutionService(
                defaultProperties,
                unusedDbTemplates,
                projectFileTemplates,
                new FakeBindingRepository(),
                new FakeVersionRepository(),
                new LocalPromptCache(),
                new PromptCacheKeyPolicy(),
                new PromptBindingMatcher(),
                new PromptRolloutPolicy(),
                new PromptSpecificityScorer());

        PromptResolutionResult result = defaultService.resolve(command().build());

        assertThat(result.source()).isEqualTo(PromptResolutionSource.PROJECT_FILE);
        assertThat(result.template().getContent()).isEqualTo("project-file-content");
    }

    @Test
    void shouldFallbackToDatabaseWhenProjectFileTemplateMissesByDefault() {
        PromptProperties defaultProperties = new PromptProperties();
        FakeTemplateRepository fallbackDbTemplates = new FakeTemplateRepository(true);
        FakeTemplateRepository missingProjectFileTemplates = new FakeTemplateRepository(false);
        FakeBindingRepository fallbackBindings = new FakeBindingRepository();
        FakeVersionRepository fallbackVersions = new FakeVersionRepository();
        fallbackVersions.items.add(PromptTemplateVersion.builder()
                .id("db-fallback")
                .templateId(TEMPLATE_DB_ID)
                .versionNo(1)
                .versionName("db-fallback-v1")
                .content("database-fallback-content")
                .status(PromptVersionStatus.PUBLISHED)
                .build());
        fallbackBindings.items.add(binding("db-fallback").build());
        DefaultPromptResolutionService defaultService = new DefaultPromptResolutionService(
                defaultProperties,
                fallbackDbTemplates,
                missingProjectFileTemplates,
                fallbackBindings,
                fallbackVersions,
                new LocalPromptCache(),
                new PromptCacheKeyPolicy(),
                new PromptBindingMatcher(),
                new PromptRolloutPolicy(),
                new PromptSpecificityScorer());

        PromptResolutionResult result = defaultService.resolve(command().build());

        assertThat(result.source()).isEqualTo(PromptResolutionSource.DATABASE);
        assertThat(result.template().getContent()).isEqualTo("database-fallback-content");
    }

    @Test
    void shouldTreatCompositePrimaryAsProjectFilePrimary() {
        PromptProperties compositeProperties = new PromptProperties();
        compositeProperties.getRepository().setPrimary(PromptProperties.RepositoryMode.COMPOSITE);
        FakeTemplateRepository compositeDbTemplates = new FakeTemplateRepository(true);
        FakeTemplateRepository projectFileTemplates = new FakeTemplateRepository(false);
        projectFileTemplates.present = true;
        projectFileTemplates.template = new PromptTemplate(
                TEMPLATE_KEY,
                PromptTemplateType.PROMPT_ENHANCER,
                "project-file-content",
                "in-memory-current");
        FakeBindingRepository compositeBindings = new FakeBindingRepository();
        FakeVersionRepository compositeVersions = new FakeVersionRepository();
        compositeVersions.items.add(PromptTemplateVersion.builder()
                .id("db-version")
                .templateId(TEMPLATE_DB_ID)
                .versionNo(1)
                .versionName("db-v1")
                .content("database-content")
                .status(PromptVersionStatus.PUBLISHED)
                .build());
        compositeBindings.items.add(binding("db-version").build());
        DefaultPromptResolutionService compositeService = new DefaultPromptResolutionService(
                compositeProperties,
                compositeDbTemplates,
                projectFileTemplates,
                compositeBindings,
                compositeVersions,
                new LocalPromptCache(),
                new PromptCacheKeyPolicy(),
                new PromptBindingMatcher(),
                new PromptRolloutPolicy(),
                new PromptSpecificityScorer());

        PromptResolutionResult result = compositeService.resolve(command().build());

        assertThat(result.source()).isEqualTo(PromptResolutionSource.PROJECT_FILE);
        assertThat(result.template().getContent()).isEqualTo("project-file-content");
    }

    @Test
    void shouldResolveDefaultBinding() {
        seedVersion("v1", 1, "default-content");
        bindings.items.add(binding("v1").build());

        PromptResolutionResult result = service.resolve(command().build());

        assertThat(result.source()).isEqualTo(PromptResolutionSource.DATABASE);
        assertThat(result.template().getContent()).isEqualTo("default-content");
        assertThat(result.version().getVersionNo()).isEqualTo(1);
    }

    @Test
    void shouldPreferProviderSpecificBinding() {
        seedVersion("default", 1, "default-content");
        seedVersion("openai", 2, "openai-content");
        bindings.items.add(binding("default").build());
        bindings.items.add(binding("openai").providerPattern("openai").build());

        PromptResolutionResult result = service.resolve(command().provider("openai").build());

        assertThat(result.version().getId()).isEqualTo("openai");
    }

    @Test
    void shouldPreferModelSpecificBinding() {
        seedVersion("provider", 1, "provider-content");
        seedVersion("model", 2, "model-content");
        bindings.items.add(binding("provider").providerPattern("openai").build());
        bindings.items.add(binding("model").providerPattern("openai").modelPattern("gpt-4*").build());

        PromptResolutionResult result = service.resolve(command().provider("openai").model("gpt-4o").build());

        assertThat(result.version().getId()).isEqualTo("model");
    }

    @Test
    void shouldPreferChatModeSpecificBinding() {
        seedVersion("default", 1, "default-content");
        seedVersion("build", 2, "build-content");
        bindings.items.add(binding("default").build());
        bindings.items.add(binding("build").chatMode("build").build());

        PromptResolutionResult result = service.resolve(command().chatMode("build").build());

        assertThat(result.version().getId()).isEqualTo("build");
    }

    @Test
    void shouldIgnoreBindingWhenFeatureFlagNotSatisfied() {
        seedVersion("default", 1, "default-content");
        seedVersion("flagged", 2, "flagged-content");
        bindings.items.add(binding("default").build());
        bindings.items.add(binding("flagged").featureFlag("prompt-v2").build());

        PromptResolutionResult result = service.resolve(command().featureFlags(Set.of()).build());

        assertThat(result.version().getId()).isEqualTo("default");
    }

    @Test
    void shouldApplyRolloutByConversationIdStably() {
        seedVersion("default", 1, "default-content");
        seedVersion("rollout", 2, "rollout-content");
        bindings.items.add(binding("default").build());
        bindings.items.add(binding("rollout").rolloutPercentage(0).priority(100).build());

        PromptResolutionResult result = service.resolve(command().conversationId("conversation-1").build());

        assertThat(result.version().getId()).isEqualTo("default");
    }

    @Test
    void shouldPreferHigherPriorityBeforeSpecificity() {
        seedVersion("specific", 1, "specific-content");
        seedVersion("priority", 2, "priority-content");
        bindings.items.add(binding("specific").providerPattern("openai").modelPattern("gpt-4*").priority(1).build());
        bindings.items.add(binding("priority").providerPattern("openai").priority(10).build());

        PromptResolutionResult result = service.resolve(command().provider("openai").model("gpt-4o").build());

        assertThat(result.version().getId()).isEqualTo("priority");
    }

    @Test
    void shouldPreferSpecificityWhenPriorityTies() {
        seedVersion("provider", 1, "provider-content");
        seedVersion("model", 2, "model-content");
        bindings.items.add(binding("provider").providerPattern("openai").priority(5).build());
        bindings.items.add(binding("model").providerPattern("openai").modelPattern("gpt-4*").priority(5).build());

        PromptResolutionResult result = service.resolve(command().provider("openai").model("gpt-4o").build());

        assertThat(result.version().getId()).isEqualTo("model");
    }

    @Test
    void shouldReturnCacheSourceOnSecondHit() {
        seedVersion("v1", 1, "default-content");
        bindings.items.add(binding("v1").build());

        PromptResolutionResult first = service.resolve(command().build());
        PromptResolutionResult second = service.resolve(command().build());

        assertThat(first.source()).isEqualTo(PromptResolutionSource.DATABASE);
        assertThat(second.source()).isEqualTo(PromptResolutionSource.CACHE);
    }

    @Test
    void shouldFallbackToServerTemplateWhenDatabaseMisses() {
        dbTemplates.present = false;
        memoryTemplates.present = true;
        memoryTemplates.template = new PromptTemplate(TEMPLATE_KEY, PromptTemplateType.PROMPT_ENHANCER, "memory-content", "in-memory-current");

        PromptResolutionResult result = service.resolve(command().build());

        assertThat(result.source()).isEqualTo(PromptResolutionSource.SERVER_FALLBACK);
        assertThat(result.template().getContent()).isEqualTo("memory-content");
    }

    @Test
    void shouldFallbackToServerTemplateWhenDatabaseVersionContentIsNull() {
        seedVersion("v1", 1, null);
        bindings.items.add(binding("v1").build());
        memoryTemplates.present = true;
        memoryTemplates.template = new PromptTemplate(TEMPLATE_KEY, PromptTemplateType.PROMPT_ENHANCER, "memory-content", "in-memory-current");

        PromptResolutionResult result = service.resolve(command().build());

        assertThat(result.source()).isEqualTo(PromptResolutionSource.SERVER_FALLBACK);
        assertThat(result.template().getContent()).isEqualTo("memory-content");
    }

    @Test
    void shouldFallbackToServerTemplateWhenDatabaseThrows() {
        dbTemplates.fail = true;
        memoryTemplates.present = true;
        memoryTemplates.template = new PromptTemplate(TEMPLATE_KEY, PromptTemplateType.PROMPT_ENHANCER, "memory-content", "in-memory-current");

        PromptResolutionResult result = service.resolve(command().build());

        assertThat(result.source()).isEqualTo(PromptResolutionSource.SERVER_FALLBACK);
        assertThat(result.template().getContent()).isEqualTo("memory-content");
    }

    @Test
    void shouldFallbackToEmergencyDefaultWhenDatabaseAndMemoryMiss() {
        dbTemplates.present = false;
        memoryTemplates.present = false;

        PromptResolutionResult result = service.resolve(command().build());

        assertThat(result.source()).isEqualTo(PromptResolutionSource.EMERGENCY_DEFAULT);
        assertThat(result.template().getVersion()).isEqualTo("emergency-default");
    }

    private PromptResolutionCommand.PromptResolutionCommandBuilder command() {
        return PromptResolutionCommand.builder()
                .templateId(TEMPLATE_KEY)
                .templateType(PromptTemplateType.PROMPT_ENHANCER)
                .environment("default")
                .runId("run-1")
                .conversationId("conversation-1")
                .featureFlags(Set.of("enabled-flag"));
    }

    private void seedVersion(String id, int versionNo, String content) {
        versions.items.add(PromptTemplateVersion.builder()
                .id(id)
                .templateId(TEMPLATE_DB_ID)
                .versionNo(versionNo)
                .versionName("v" + versionNo)
                .content(content)
                .status(PromptVersionStatus.PUBLISHED)
                .build());
    }

    private static PromptProperties databasePrimaryProperties() {
        PromptProperties properties = new PromptProperties();
        properties.getRepository().setPrimary(PromptProperties.RepositoryMode.DATABASE_PRIMARY);
        return properties;
    }

    private PromptBinding.PromptBindingBuilder binding(String versionId) {
        return PromptBinding.builder()
                .templateId(TEMPLATE_DB_ID)
                .versionId(versionId)
                .priority(0)
                .rolloutPercentage(100)
                .status(PromptBindingStatus.ENABLED);
    }

    private static class FakeTemplateRepository implements PromptTemplateRepository {
        private boolean present;
        private boolean fail;
        private PromptTemplate template = new PromptTemplate(TEMPLATE_KEY, PromptTemplateType.PROMPT_ENHANCER, "db-current", "db-current");

        FakeTemplateRepository(boolean present) {
            this.present = present;
        }

        @Override
        public Optional<PromptTemplate> findById(PromptTemplateId id) {
            if (fail) {
                throw new IllegalStateException("db down");
            }
            return present ? Optional.ofNullable(template) : Optional.empty();
        }

        @Override
        public Optional<PromptTemplateId> findStorageIdByTemplateKey(PromptTemplateId id) {
            return present ? Optional.of(TEMPLATE_DB_ID) : Optional.empty();
        }
    }

    private static class FakeBindingRepository implements PromptBindingRepository {
        private final List<PromptBinding> items = new ArrayList<>();

        @Override
        public PromptBinding save(PromptBinding binding) {
            items.add(binding);
            return binding;
        }

        @Override
        public Optional<PromptBinding> findById(String id) {
            return items.stream().filter(binding -> id.equals(binding.getId())).findFirst();
        }

        @Override
        public List<PromptBinding> findByTemplateId(PromptTemplateId templateId) {
            return items.stream().filter(binding -> templateId.equals(binding.getTemplateId())).toList();
        }
    }

    private static class FakeVersionRepository implements PromptTemplateVersionRepository {
        private final List<PromptTemplateVersion> items = new ArrayList<>();

        @Override
        public PromptTemplateVersion save(PromptTemplateVersion version) {
            items.add(version);
            return version;
        }

        @Override
        public Optional<PromptTemplateVersion> findById(String id) {
            return items.stream().filter(version -> id.equals(version.getId())).findFirst();
        }

        @Override
        public List<PromptTemplateVersion> findByTemplateId(PromptTemplateId templateId) {
            return items.stream().filter(version -> templateId.equals(version.getTemplateId())).toList();
        }
    }
}
