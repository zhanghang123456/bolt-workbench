package com.bolt.workbench.backend.modules.llm.application;

import static com.bolt.workbench.backend.common.exception.BizGuards.requireNonNull;
import static com.bolt.workbench.backend.common.exception.BizGuards.requireText;

import dev.langchain4j.service.AiServices;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 使用 AiServices 承载 starter template 分类，避免新接口继续暴露通用 llm utility 外壳。
 */
@Service
@RequiredArgsConstructor
public class StarterTemplateSelectionApplicationService {

    private static final Pattern TEMPLATE_PATTERN = Pattern.compile("<templateName>(.*?)</templateName>", Pattern.DOTALL);
    private static final Pattern TITLE_PATTERN = Pattern.compile("<title>(.*?)</title>", Pattern.DOTALL);
    private static final String BLANK_TEMPLATE = "blank";
    private static final List<StarterTemplateOption> STARTER_TEMPLATE_OPTIONS = List.of(
            new StarterTemplateOption("Expo App", "Expo starter template for building cross-platform mobile apps", List.of("mobile", "expo", "mobile-app", "android", "iphone")),
            new StarterTemplateOption("Basic Astro", "Lightweight Astro starter template for building fast static websites", List.of("astro", "blog", "performance")),
            new StarterTemplateOption("Qwik Typescript", "Qwik framework starter with TypeScript for building resumable applications", List.of("qwik", "typescript", "performance", "resumable")),
            new StarterTemplateOption("Remix Typescript", "Remix framework starter with TypeScript for full-stack web applications", List.of("remix", "typescript", "fullstack", "react")),
            new StarterTemplateOption("Slidev", "Slidev starter template for creating developer-friendly presentations using Markdown", List.of("slidev", "presentation", "markdown")),
            new StarterTemplateOption("Sveltekit", "SvelteKit starter template for building fast, efficient web applications", List.of("svelte", "sveltekit", "typescript")),
            new StarterTemplateOption("Vanilla Vite", "Minimal Vite starter template for vanilla JavaScript projects", List.of("vite", "vanilla-js", "minimal")),
            new StarterTemplateOption("Vite React", "React starter template powered by Vite for fast development experience", List.of("react", "vite", "frontend", "website", "app")),
            new StarterTemplateOption("Vite Typescript", "Vite starter template with TypeScript configuration for type-safe development", List.of("vite", "typescript", "minimal")),
            new StarterTemplateOption("Vue", "Vue.js starter template with modern tooling and best practices", List.of("vue", "typescript", "frontend")),
            new StarterTemplateOption("Angular", "A modern Angular starter template with TypeScript support and best practices configuration", List.of("angular", "typescript", "frontend", "spa")),
            new StarterTemplateOption("SolidJS", "Lightweight SolidJS starter template for building fast static websites", List.of("solidjs")));

    private final ConfigOnlyModelBridgeFactory configOnlyModelBridgeFactory;

    /**
     * 解析用户需求并输出结构化模板结果；模型回复缺字段时回退到 blank。
     */
    public StarterTemplateSelectionResult select(StarterTemplateSelectionCommand command) {
        StarterTemplateSelectionCommand safeCommand = requireNonNull(command, "command is required");
        String message = requireText(safeCommand.getMessage(), "message is required");
        LlmCallApplicationService.ResolvedModelBridge bridge = configOnlyModelBridgeFactory.create(
                safeCommand.getProviderName(),
                safeCommand.getModel(),
                false,
                com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase.LLM_CALL);
        StarterTemplateClassifier aiService = AiServices.create(StarterTemplateClassifier.class, bridge.getChatModel());
        String rawSelection = aiService.selectStarterTemplate(buildSelectionPrompt(message));
        return parseSelection(rawSelection).orElseGet(this::blankSelection);
    }

    /**
     * 把模板目录和用户需求拼成单轮 prompt，保持现有 XML 选择协议不变。
     */
    private String buildSelectionPrompt(String message) {
        StringBuilder builder = new StringBuilder("""
                You are an experienced developer who helps people choose the best starter template for their projects.
                IMPORTANT: Vite is preferred.
                IMPORTANT: Only choose shadcn templates if the user explicitly asks for shadcn.

                Available templates:
                <template>
                  <name>blank</name>
                  <description>Empty starter for simple scripts and trivial tasks that don't require a full template setup</description>
                  <tags>basic, script</tags>
                </template>
                """);
        for (StarterTemplateOption option : STARTER_TEMPLATE_OPTIONS) {
            builder.append("""

                    <template>
                      <name>""").append(option.getTemplate()).append("</name>\n")
                    .append("  <description>").append(option.getDescription()).append("</description>\n")
                    .append("  <tags>").append(String.join(", ", option.getTags())).append("</tags>\n")
                    .append("</template>\n");
        }
        builder.append("""

                Response Format:
                <selection>
                  <templateName>{selected template name}</templateName>
                  <title>{a proper title for the project}</title>
                </selection>

                Instructions:
                1. For trivial tasks and simple scripts, always recommend the blank template.
                2. For more complex projects, recommend templates from the provided list.
                3. Follow the exact XML format.
                4. Consider both technical requirements and tags.
                5. If no close match exists, recommend the blank template.
                6. Provide only the selection tags, no additional text.

                User request:
                """).append(message);
        return builder.toString();
    }

    /**
     * 只接受当前模板目录中的名称，避免模型幻觉出不存在的模板 key。
     */
    private Optional<StarterTemplateSelectionResult> parseSelection(String rawSelection) {
        if (rawSelection == null || rawSelection.isBlank()) {
            return Optional.empty();
        }
        Matcher templateMatcher = TEMPLATE_PATTERN.matcher(rawSelection);
        if (!templateMatcher.find()) {
            return Optional.empty();
        }
        String template = templateMatcher.group(1).trim();
        Matcher titleMatcher = TITLE_PATTERN.matcher(rawSelection);
        String title = titleMatcher.find() ? titleMatcher.group(1).trim() : "";
        if (!BLANK_TEMPLATE.equals(template)
                && STARTER_TEMPLATE_OPTIONS.stream().noneMatch(option -> option.getTemplate().equals(template))) {
            return Optional.empty();
        }
        return Optional.of(new StarterTemplateSelectionResult(template, title));
    }

    /**
     * 解析失败时统一回退 blank，保持前端首轮聊天仍可直接继续。
     */
    private StarterTemplateSelectionResult blankSelection() {
        return new StarterTemplateSelectionResult(BLANK_TEMPLATE, "");
    }

    /**
     * AiServices 只承载一次性任务调用，具体提示词由应用服务拼装。
     */
    private interface StarterTemplateClassifier {

        String selectStarterTemplate(String prompt);
    }

    /**
     * 后端只需要最小模板事实，保持与前端模板常量的一致命名即可。
     */
    @Getter
    @RequiredArgsConstructor
    private static class StarterTemplateOption {
        private final String template;
        private final String description;
        private final List<String> tags;
    }

    /**
     * 结构化结果只暴露模板标识与标题，避免新接口再次返回 legacy 顶层 text。
     */
    public record StarterTemplateSelectionResult(String template, String title) {
    }
}
