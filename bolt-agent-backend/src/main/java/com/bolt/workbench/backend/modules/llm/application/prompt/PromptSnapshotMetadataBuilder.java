package com.bolt.workbench.backend.modules.llm.application.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptRenderContext;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 构建 Prompt snapshot metadata，避免各调用方散落拼装。
 */
public class PromptSnapshotMetadataBuilder {

    public Map<String, Object> build(PromptRenderResult renderResult, PromptRenderContext context) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (context != null && context.getMetadata() != null) {
            metadata.putAll(context.getMetadata());
        }
        if (context != null) {
            metadata.put("traceId", context.getTraceId());
            metadata.put("locale", context.getLocale());
            metadata.put("environment", context.getEnvironment());
            metadata.put("featureFlags", context.getFeatureFlags());
        }
        if (renderResult != null && renderResult.resolution() != null) {
            metadata.put("resolutionSource", renderResult.resolution().source());
            metadata.put("bindingId", renderResult.resolution().binding() == null ? null : renderResult.resolution().binding().getId());
        }
        metadata.values().removeIf(java.util.Objects::isNull);
        return Map.copyOf(metadata);
    }
}
