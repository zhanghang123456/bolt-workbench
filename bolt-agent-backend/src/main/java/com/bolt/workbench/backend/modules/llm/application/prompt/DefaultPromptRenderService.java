package com.bolt.workbench.backend.modules.llm.application.prompt;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.llm.domain.PromptRendererType;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptChecksumCalculator;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptVariableSchemaParser;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptVariableValidator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;

/**
 * 默认 Prompt 渲染实现：支持 SIMPLE_PLACEHOLDER / RAW，并生成稳定 hash。
 */
@RequiredArgsConstructor
public class DefaultPromptRenderService implements PromptRenderService {

    private static final Pattern VARIABLE_PATTERN = Pattern.compile("\\{\\{\\s*([a-zA-Z0-9_.-]+)\\s*}}");

    private final PromptVariableValidator variableValidator;
    private final PromptVariableSchemaParser schemaParser;
    private final PromptChecksumCalculator checksumCalculator;

    @Override
    public PromptRenderResult render(PromptRenderCommand command) {
        PromptResolutionResult resolution = command.resolution();
        if (resolution == null || resolution.template() == null) {
            throw new BizException(ErrorCodes.PROMPT_RENDER_FAILED, "Prompt resolution result must not be null");
        }
        PromptTemplate template = resolution.template();
        PromptTemplateVersion version = resolution.version();
        Map<String, Object> variableSchema = version == null ? Map.of() : version.getVariableSchema();
        Map<String, Object> variables = command.variables();
        variableValidator.validate(variableSchema, variables);
        PromptRendererType rendererType = command.rendererType() != null
                ? command.rendererType()
                : version != null && version.getRendererType() != null ? version.getRendererType() : PromptRendererType.SIMPLE_PLACEHOLDER;
        Rendered rendered = switch (rendererType) {
            case RAW -> new Rendered(template.getContent(), Map.of());
            case SIMPLE_PLACEHOLDER -> renderSimple(template.getContent(), variableSchema, variables);
            case MUSTACHE -> throw new BizException(ErrorCodes.PROMPT_RENDER_FAILED, "MUSTACHE renderer is reserved but not enabled");
        };
        String contentHash = version != null && version.getContentHash() != null
                ? version.getContentHash()
                : checksumCalculator.sha256(template.getContent());
        return PromptRenderResult.builder()
                .template(template)
                .version(version)
                .renderedContent(rendered.content())
                .contentHash(contentHash)
                .renderedContentHash(checksumCalculator.sha256(rendered.content()))
                .usedVariables(rendered.usedVariables())
                .resolution(resolution)
                .build();
    }

    private Rendered renderSimple(String content, Map<String, Object> variableSchema, Map<String, Object> variables) {
        Matcher matcher = VARIABLE_PATTERN.matcher(content == null ? "" : content);
        StringBuilder builder = new StringBuilder();
        Map<String, Object> used = new LinkedHashMap<>();
        var optionalVariables = schemaParser.optionalVariables(variableSchema);
        int cursor = 0;
        while (matcher.find()) {
            builder.append(content, cursor, matcher.start());
            String variableName = matcher.group(1);
            if (variables.containsKey(variableName) && variables.get(variableName) != null) {
                Object value = variables.get(variableName);
                builder.append(value);
                used.put(variableName, value);
            } else if (optionalVariables.contains(variableName)) {
                builder.append("");
            } else {
                throw new BizException(
                        ErrorCodes.PROMPT_RENDER_VARIABLE_MISSING,
                        "Missing prompt template variable: " + variableName,
                        Map.of("missingVariables", java.util.List.of(variableName)));
            }
            cursor = matcher.end();
        }
        builder.append(content, cursor, content.length());
        return new Rendered(builder.toString(), Map.copyOf(used));
    }

    private record Rendered(String content, Map<String, Object> usedVariables) {
    }
}
