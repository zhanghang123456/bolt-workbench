package com.bolt.workbench.backend.modules.llm.infrastructure.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 仅支持 {{name}} 占位符替换，避免在阶段 1.3 引入额外模板引擎依赖。
 */
@Component
public class PromptTemplateRenderer {

    private static final Pattern VARIABLE_PATTERN = Pattern.compile("\\{\\{\\s*([a-zA-Z0-9_.-]+)\\s*}}");

    /**
     * 渲染时严格校验变量完整性，避免静默输出错误 prompt。
     */
    public String render(PromptTemplate template, Map<String, Object> variables) {
        if (template == null) {
            throw new IllegalArgumentException("Prompt template must not be null");
        }
        if (template.getContent() == null || template.getContent().isBlank()) {
            throw new IllegalArgumentException("Prompt template content must not be empty");
        }
        if (variables == null) {
            throw new IllegalArgumentException("Prompt template variables must not be null");
        }

        Matcher matcher = VARIABLE_PATTERN.matcher(template.getContent());
        StringBuilder rendered = new StringBuilder();
        int cursor = 0;
        while (matcher.find()) {
            rendered.append(template.getContent(), cursor, matcher.start());
            String variableName = matcher.group(1);
            if (!variables.containsKey(variableName)) {
                throw new IllegalArgumentException("Missing prompt template variable: " + variableName);
            }
            Object value = variables.get(variableName);
            if (value == null) {
                throw new IllegalArgumentException("Prompt template variable must not be null: " + variableName);
            }
            rendered.append(value);
            cursor = matcher.end();
        }
        rendered.append(template.getContent(), cursor, template.getContent().length());
        return rendered.toString();
    }
}
