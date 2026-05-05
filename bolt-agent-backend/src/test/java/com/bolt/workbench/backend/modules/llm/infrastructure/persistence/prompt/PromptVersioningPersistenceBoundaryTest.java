package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt;

import static org.assertj.core.api.Assertions.assertThat;

import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.mapper.PromptBindingMapper;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.mapper.PromptRenderSnapshotMapper;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.mapper.PromptTemplateMapper;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.mapper.PromptTemplateVersionMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class PromptVersioningPersistenceBoundaryTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V20260506_009__create_prompt_versioning_tables.sql");
    private static final Path PROMPT_PERSISTENCE_ROOT = Path.of(
            "src/main/java/com/bolt/workbench/backend/modules/llm/infrastructure/persistence/prompt");

    @Test
    void migrationShouldDeclareRequiredPromptVersioningTablesAndConstraints() throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql).contains(
                "CREATE TABLE IF NOT EXISTS agent_prompt_template",
                "CREATE TABLE IF NOT EXISTS agent_prompt_template_version",
                "CREATE TABLE IF NOT EXISTS agent_prompt_binding",
                "CREATE TABLE IF NOT EXISTS agent_prompt_render_snapshot",
                "uk_agent_prompt_template_template_key",
                "uk_agent_prompt_template_version_tid_ver",
                "uk_agent_prompt_template_version_tid_name");
        assertThat(sql).contains("JSONB");
        assertThat(sql).doesNotContain("DROP TABLE", "DROP COLUMN", "DROP CONSTRAINT");
    }

    @Test
    void migrationShouldContainContractMinimumColumns() throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql).contains(
                "template_key",
                "template_type",
                "description",
                "metadata_json",
                "version_no",
                "version_name",
                "renderer_type",
                "variable_schema",
                "output_contract",
                "content_hash",
                "published_at",
                "archived_at",
                "feature_flag",
                "rollout_percentage",
                "context_snapshot_id",
                "rendered_content_hash",
                "variables_json",
                "rendered_content");
    }

    @Test
    void promptMappersShouldBeUnderInfrastructurePersistenceAndExtendBaseMapper() {
        List<Class<?>> mapperTypes = List.of(
                PromptTemplateMapper.class,
                PromptTemplateVersionMapper.class,
                PromptBindingMapper.class,
                PromptRenderSnapshotMapper.class);

        assertThat(mapperTypes)
                .allSatisfy(type -> {
                    assertThat(type.getPackageName()).contains(".infrastructure.persistence.prompt.mapper");
                    assertThat(type.getInterfaces()).extracting(Class::getName).contains("com.mybatisflex.core.BaseMapper");
                });
    }

    @Test
    void shouldNotGenerateCrudServiceOrControllerForPromptPersistence() throws IOException {
        try (Stream<Path> files = Files.walk(PROMPT_PERSISTENCE_ROOT)) {
            assertThat(files.filter(Files::isRegularFile).map(path -> path.getFileName().toString()).toList())
                    .noneMatch(name -> name.endsWith("Service.java") || name.endsWith("Controller.java"));
        }
    }
}
