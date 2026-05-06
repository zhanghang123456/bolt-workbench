package com.bolt.workbench.backend.modules.llm.application.prompt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.llm.domain.PromptRendererType;
import com.bolt.workbench.backend.modules.llm.domain.PromptResolutionSource;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import com.bolt.workbench.backend.modules.llm.domain.PromptVersionStatus;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptChecksumCalculator;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptVariableSchemaParser;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptVariableValidator;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DefaultPromptRenderServiceTest {

    private final PromptVariableSchemaParser schemaParser = new PromptVariableSchemaParser();
    private final PromptChecksumCalculator checksumCalculator = new PromptChecksumCalculator();
    private final DefaultPromptRenderService service = new DefaultPromptRenderService(
            new PromptVariableValidator(schemaParser),
            schemaParser,
            checksumCalculator);

    @Test
    void shouldRenderSimplePlaceholderVariables() {
        String template = "Hello " + placeholder("name");

        PromptRenderResult result = service.render(command(template, schema("name"), Map.of("name", "Bolt")));

        assertThat(result.renderedContent()).isEqualTo("Hello Bolt");
        assertThat(result.usedVariables()).containsEntry("name", "Bolt");
        assertThat(result.contentHash()).isEqualTo(checksumCalculator.sha256(template));
        assertThat(result.renderedContentHash()).isEqualTo(checksumCalculator.sha256("Hello Bolt"));
    }

    @Test
    void shouldThrowBizExceptionWhenRequiredVariableMissing() {
        PromptRenderCommand command = command("Hello " + placeholder("name"), schema("name"), Map.of());

        assertThatThrownBy(() -> service.render(command))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCodes.PROMPT_RENDER_VARIABLE_MISSING);
    }

    @Test
    void shouldAllowOptionalVariableMissing() {
        Map<String, Object> schema = Map.of("optional", java.util.List.of("suffix"));

        PromptRenderResult result = service.render(command("Hello" + placeholder("suffix"), schema, Map.of()));

        assertThat(result.renderedContent()).isEqualTo("Hello");
        assertThat(result.usedVariables()).isEmpty();
    }

    @Test
    void shouldNotReplaceRawRenderer() {
        String template = "Hello " + placeholder("name");
        PromptRenderCommand command = PromptRenderCommand.builder()
                .resolution(resolution(template, Map.of(), PromptRendererType.RAW))
                .variables(Map.of("name", "Bolt"))
                .build();

        PromptRenderResult result = service.render(command);

        assertThat(result.renderedContent()).isEqualTo(template);
        assertThat(result.usedVariables()).isEmpty();
    }

    @Test
    void shouldGenerateStableHash() {
        String template = "Hello " + placeholder("name");
        PromptRenderResult first = service.render(command(template, schema("name"), Map.of("name", "Bolt")));
        PromptRenderResult second = service.render(command(template, schema("name"), Map.of("name", "Bolt")));

        assertThat(first.renderedContentHash()).isEqualTo(second.renderedContentHash());
    }

    @Test
    void shouldRenderLargeTextVariable() {
        String large = "x".repeat(10_000);

        PromptRenderResult result = service.render(command("Content: " + placeholder("body"), schema("body"), Map.of("body", large)));

        assertThat(result.renderedContent()).isEqualTo("Content: " + large);
    }

    private PromptRenderCommand command(String content, Map<String, Object> schema, Map<String, Object> variables) {
        return PromptRenderCommand.builder()
                .resolution(resolution(content, schema, PromptRendererType.SIMPLE_PLACEHOLDER))
                .variables(variables)
                .build();
    }

    private Map<String, Object> schema(String required) {
        return Map.of("required", java.util.List.of(required));
    }

    private String placeholder(String name) {
        return "{" + "{" + name + "}" + "}";
    }

    private PromptResolutionResult resolution(String content, Map<String, Object> schema, PromptRendererType rendererType) {
        PromptTemplateId id = PromptTemplateId.of("test.template");
        PromptTemplate template = new PromptTemplate(id, PromptTemplateType.SYSTEM, content, "v1");
        PromptTemplateVersion version = PromptTemplateVersion.builder()
                .id("version-1")
                .templateId(id)
                .versionNo(1)
                .versionName("v1")
                .content(content)
                .rendererType(rendererType)
                .variableSchema(schema)
                .contentHash(checksumCalculator.sha256(content))
                .status(PromptVersionStatus.PUBLISHED)
                .build();
        return PromptResolutionResult.builder()
                .template(template)
                .version(version)
                .source(PromptResolutionSource.DATABASE)
                .build();
    }
}
