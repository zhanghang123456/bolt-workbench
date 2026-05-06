package com.bolt.workbench.backend.modules.llm.application.prompt;

import static org.assertj.core.api.Assertions.assertThat;

import com.bolt.workbench.backend.modules.llm.domain.PromptBinding;
import com.bolt.workbench.backend.modules.llm.domain.PromptBindingRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptBindingStatus;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderSnapshot;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderSnapshotRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersionRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptVersionStatus;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptChecksumCalculator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DefaultPromptPublicationApplicationServiceTest {

    private static final PromptTemplateId TEMPLATE_KEY = PromptTemplateId.of("chat.main.system");
    private static final PromptTemplateId STORAGE_ID = PromptTemplateId.of("1001");

    private final FakeTemplateRepository templates = new FakeTemplateRepository();
    private final FakeVersionRepository versions = new FakeVersionRepository();
    private final FakeBindingRepository bindings = new FakeBindingRepository();
    private final FakeSnapshotRepository snapshots = new FakeSnapshotRepository();
    private final RecordingInvalidator invalidator = new RecordingInvalidator();
    private final DefaultPromptPublicationApplicationService service = new DefaultPromptPublicationApplicationService(
            templates,
            versions,
            bindings,
            snapshots,
            invalidator,
            new PromptChecksumCalculator());

    @Test
    void shouldCreateDraftVersion() {
        PromptTemplateVersion version = service.createDraftVersion(new PromptPublicationApplicationService.CreateVersionCommand(
                TEMPLATE_KEY,
                PromptTemplateType.CHAT_SYSTEM,
                "draft-one",
                "system context",
                Map.of("context", Map.of("type", "string")),
                Map.of(),
                "initial draft",
                "admin"));

        assertThat(version.getId()).isNotBlank();
        assertThat(version.getTemplateId()).isEqualTo(STORAGE_ID);
        assertThat(version.getVersionNo()).isEqualTo(1);
        assertThat(version.getStatus()).isEqualTo(PromptVersionStatus.DRAFT);
        assertThat(version.getContentHash()).hasSize(64);
        assertThat(invalidator.invalidated).isEmpty();
    }

    @Test
    void shouldPublishVersionAndInvalidateCache() {
        PromptTemplateVersion draft = seedVersion("v1", PromptVersionStatus.DRAFT);

        PromptTemplateVersion published = service.publishVersion(draft.getId());

        assertThat(published.getStatus()).isEqualTo(PromptVersionStatus.PUBLISHED);
        assertThat(published.getPublishedAt()).isNotNull();
        assertThat(invalidator.invalidated).containsExactly(TEMPLATE_KEY);
    }

    @Test
    void shouldCreateBindingAndInvalidateCache() {
        PromptTemplateVersion published = seedVersion("v1", PromptVersionStatus.PUBLISHED);

        PromptBinding binding = service.upsertBinding(new PromptPublicationApplicationService.UpsertBindingCommand(
                null,
                TEMPLATE_KEY,
                published.getId(),
                "build",
                "openai",
                "gpt-4*",
                "zh-CN",
                "default",
                null,
                10,
                100));

        assertThat(binding.getId()).isNotBlank();
        assertThat(binding.getTemplateId()).isEqualTo(STORAGE_ID);
        assertThat(binding.getVersionId()).isEqualTo("v1");
        assertThat(binding.getStatus()).isEqualTo(PromptBindingStatus.ENABLED);
        assertThat(invalidator.invalidated).containsExactly(TEMPLATE_KEY);
    }

    @Test
    void shouldRollbackBindingByPointingToOldVersion() {
        PromptTemplateVersion oldVersion = seedVersion("old", PromptVersionStatus.PUBLISHED);
        PromptTemplateVersion newVersion = seedVersion("new", PromptVersionStatus.PUBLISHED);
        PromptBinding binding = service.upsertBinding(new PromptPublicationApplicationService.UpsertBindingCommand(
                null, TEMPLATE_KEY, newVersion.getId(), null, null, null, null, "default", null, 0, 100));
        invalidator.invalidated.clear();

        PromptBinding rolledBack = service.upsertBinding(new PromptPublicationApplicationService.UpsertBindingCommand(
                binding.getId(), TEMPLATE_KEY, oldVersion.getId(), null, null, null, null, "default", null, 0, 100));

        assertThat(rolledBack.getId()).isEqualTo(binding.getId());
        assertThat(rolledBack.getVersionId()).isEqualTo("old");
        assertThat(versions.items).extracting(PromptTemplateVersion::getId).containsExactly("old", "new");
        assertThat(invalidator.invalidated).containsExactly(TEMPLATE_KEY);
    }

    @Test
    void shouldDisableBindingAndInvalidateCache() {
        PromptTemplateVersion published = seedVersion("v1", PromptVersionStatus.PUBLISHED);
        PromptBinding binding = service.upsertBinding(new PromptPublicationApplicationService.UpsertBindingCommand(
                null, TEMPLATE_KEY, published.getId(), null, null, null, null, "default", null, 0, 100));
        invalidator.invalidated.clear();

        PromptBinding disabled = service.disableBinding(binding.getId());

        assertThat(disabled.getStatus()).isEqualTo(PromptBindingStatus.DISABLED);
        assertThat(invalidator.invalidated).containsExactly(TEMPLATE_KEY);
    }

    @Test
    void shouldFindRenderSnapshotsByRunId() {
        snapshots.items.add(PromptRenderSnapshot.builder().id("s1").runId("run-1").build());
        snapshots.items.add(PromptRenderSnapshot.builder().id("s2").runId("run-2").build());

        assertThat(service.findSnapshotsByRunId("run-1"))
                .extracting(PromptRenderSnapshot::getId)
                .containsExactly("s1");
    }

    private PromptTemplateVersion seedVersion(String id, PromptVersionStatus status) {
        return versions.save(PromptTemplateVersion.builder()
                .id(id)
                .templateId(STORAGE_ID)
                .versionNo(versions.items.size() + 1)
                .versionName(id)
                .content("content-" + id)
                .status(status)
                .build());
    }

    private static class FakeTemplateRepository implements PromptTemplateRepository {
        private final PromptTemplate template = new PromptTemplate(TEMPLATE_KEY, PromptTemplateType.CHAT_SYSTEM, null, "admin");

        @Override
        public Optional<PromptTemplate> findById(PromptTemplateId id) {
            return TEMPLATE_KEY.equals(id) ? Optional.of(template) : Optional.empty();
        }

        @Override
        public List<PromptTemplate> findAll() {
            return List.of(template);
        }

        @Override
        public Optional<PromptTemplateId> findStorageIdByTemplateKey(PromptTemplateId id) {
            return TEMPLATE_KEY.equals(id) ? Optional.of(STORAGE_ID) : Optional.empty();
        }

        @Override
        public Optional<PromptTemplateId> findTemplateKeyByStorageId(PromptTemplateId storageId) {
            return STORAGE_ID.equals(storageId) ? Optional.of(TEMPLATE_KEY) : Optional.empty();
        }
    }

    private static class FakeVersionRepository implements PromptTemplateVersionRepository {
        private final List<PromptTemplateVersion> items = new ArrayList<>();
        private int sequence = 1;

        @Override
        public PromptTemplateVersion save(PromptTemplateVersion version) {
            if (version.getId() == null || version.getId().isBlank()) {
                version.setId("generated-" + sequence++);
            }
            findById(version.getId()).ifPresent(items::remove);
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

    private static class FakeBindingRepository implements PromptBindingRepository {
        private final List<PromptBinding> items = new ArrayList<>();
        private int sequence = 1;

        @Override
        public PromptBinding save(PromptBinding binding) {
            if (binding.getId() == null || binding.getId().isBlank()) {
                binding.setId("binding-" + sequence++);
            }
            findById(binding.getId()).ifPresent(items::remove);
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

    private static class FakeSnapshotRepository implements PromptRenderSnapshotRepository {
        private final List<PromptRenderSnapshot> items = new ArrayList<>();

        @Override
        public PromptRenderSnapshot save(PromptRenderSnapshot snapshot) {
            items.add(snapshot);
            return snapshot;
        }

        @Override
        public Optional<PromptRenderSnapshot> findById(String id) {
            return items.stream().filter(snapshot -> id.equals(snapshot.getId())).findFirst();
        }

        @Override
        public List<PromptRenderSnapshot> findByRunId(String runId) {
            return items.stream().filter(snapshot -> runId.equals(snapshot.getRunId())).toList();
        }
    }

    private static class RecordingInvalidator implements PromptCacheInvalidator {
        private final List<PromptTemplateId> invalidated = new ArrayList<>();

        @Override
        public void invalidateTemplate(PromptTemplateId templateId) {
            invalidated.add(templateId);
        }
    }
}
