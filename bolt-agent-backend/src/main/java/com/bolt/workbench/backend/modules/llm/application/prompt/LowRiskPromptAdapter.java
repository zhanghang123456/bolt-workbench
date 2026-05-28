package com.bolt.workbench.backend.modules.llm.application.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptRenderContext;
import com.bolt.workbench.backend.modules.llm.domain.PromptResolutionSource;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * T09 低风险链路 Prompt 适配器：优先走 resolution/render/snapshot，失败时回退旧模板输出。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LowRiskPromptAdapter {

    private final PromptResolutionService resolutionService;
    private final PromptRenderService renderService;
    private final PromptSnapshotApplicationService snapshotApplicationService;

    /**
     * 执行 resolution/render/snapshot 标准链路；异常或 emergency 时交给调用方服务端 fallback。
     */
    public RenderedPrompt render(
            PromptTemplateId templateId,
            PromptTemplateType templateType,
            PromptRenderContext context,
            Map<String, Object> variables,
            Supplier<String> fallbackSupplier
    ) {
        try {
            PromptResolutionResult resolution = resolutionService.resolve(PromptResolutionCommand.builder()
                    .templateId(templateId)
                    .templateType(templateType)
                    .chatMode(context == null ? null : context.getChatMode())
                    .provider(context == null ? null : context.getProvider())
                    .model(context == null ? null : context.getModel())
                    .locale(context == null ? null : context.getLocale())
                    .environment(context == null ? null : context.getEnvironment())
                    .featureFlags(context == null || context.getFeatureFlags() == null ? Set.of() : context.getFeatureFlags())
                    .runId(context == null ? null : context.getRunId())
                    .conversationId(context == null ? null : context.getConversationId())
                    .build());
            if (resolution.source() == PromptResolutionSource.EMERGENCY_DEFAULT) {
                return fallback(fallbackSupplier, resolution.source());
            }
            PromptRenderResult renderResult = renderService.render(PromptRenderCommand.builder()
                    .resolution(resolution)
                    .variables(variables == null ? Map.of() : variables)
                    .build());
            snapshotApplicationService.recordSnapshot(renderResult, enrichContext(context, variables));
            logRenderedPrompt(templateId, resolution, renderResult);
            return new RenderedPrompt(renderResult.renderedContent(), resolution.source(), renderResult.renderedContentHash());
        } catch (RuntimeException exception) {
            log.warn("Low-risk prompt adapter fallback templateId={}: {}", templateId.value(), exception.getMessage());
            return fallback(fallbackSupplier, PromptResolutionSource.SERVER_FALLBACK);
        }
    }

    /**
     * 统一校验 fallback 内容，避免空模板继续进入模型调用。
     */
    private RenderedPrompt fallback(Supplier<String> fallbackSupplier, PromptResolutionSource source) {
        if (fallbackSupplier == null) {
            throw new IllegalStateException("Prompt fallback supplier must not be null");
        }
        String fallbackContent = fallbackSupplier.get();
        if (fallbackContent == null || fallbackContent.isBlank()) {
            throw new IllegalStateException("Prompt fallback content must not be empty");
        }
        logFallbackPrompt(source, fallbackContent);
        return new RenderedPrompt(fallbackContent, source, null);
    }

    /**
     * 标准链路成功时记录 prompt 来源、版本与 hash，完整内容仅在 DEBUG 输出。
     */
    private void logRenderedPrompt(
            PromptTemplateId templateId,
            PromptResolutionResult resolution,
            PromptRenderResult renderResult) {
        String versionName = resolution == null || resolution.version() == null
                ? null
                : resolution.version().getVersionName();
        String renderedContent = renderResult == null ? null : renderResult.renderedContent();
        log.info("Prompt rendered templateId={} source={} version={} renderedHash={} length={}",
                templateId.value(),
                resolution == null ? null : resolution.source(),
                versionName,
                renderResult == null ? null : renderResult.renderedContentHash(),
                renderedContent == null ? 0 : renderedContent.length());
        log.debug("Prompt rendered content templateId={} content={}", templateId.value(), renderedContent);
    }

    /**
     * fallback 路径保留可观测性；source 表示触发 fallback 的解析结果或异常路径。
     */
    private void logFallbackPrompt(PromptResolutionSource source, String fallbackContent) {
        log.info("Prompt fallback rendered source={} length={}",
                source,
                fallbackContent == null ? 0 : fallbackContent.length());
        log.debug("Prompt fallback content source={} content={}", source, fallbackContent);
    }

    /**
     * 将实际变量写回 snapshot 上下文，便于排查渲染差异且仍走统一脱敏。
     */
    private PromptRenderContext enrichContext(PromptRenderContext context, Map<String, Object> variables) {
        if (context == null) {
            return PromptRenderContext.builder().variables(variables).build();
        }
        context.setVariables(variables);
        return context;
    }

    @Value
    public static class RenderedPrompt {
        String content;
        PromptResolutionSource source;
        String renderedContentHash;
    }
}
