package com.bolt.workbench.backend.modules.model.api;

import com.bolt.workbench.backend.infrastructure.web.RequestContextExtractor;
import com.bolt.workbench.backend.modules.model.application.ModelCatalogApplicationService;
import com.bolt.workbench.backend.modules.model.application.ModelCatalogQuery;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityRequirement;
import com.bolt.workbench.backend.modules.model.api.dto.response.ModelsResponseDto;
import com.bolt.workbench.backend.modules.model.api.mapper.ModelApiMapper;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelTaskType;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;

@RestController
@RequestMapping("/api/models")
@RequiredArgsConstructor
public class ModelCatalogController {

    private final ModelCatalogApplicationService modelCatalogApplicationService;
    private final RequestContextExtractor requestContextExtractor;

    /**
     * 在保持旧 `/api/models` 结构不变的前提下，按请求参数可选附加能力校验。
     */
    @GetMapping
    public ModelsResponseDto getModels(
            @RequestParam(name = "validation-mode", required = false) String validationMode,
            @RequestParam(name = "require-streaming", defaultValue = "false") boolean requireStreaming,
            @RequestParam(name = "require-tool-calling", defaultValue = "false") boolean requireToolCalling,
            @RequestParam(name = "require-structured-output", defaultValue = "false") boolean requireStructuredOutput,
            @RequestParam(name = "require-vision", defaultValue = "false") boolean requireVision,
            @RequestParam(name = "require-image-input", defaultValue = "false") boolean requireImageInput,
            @RequestParam(name = "min-context-window", required = false) Integer minContextWindow,
            @RequestParam(name = "min-output-tokens", required = false) Integer minOutputTokens,
            @RequestParam(name = "task-type", required = false) ModelTaskType taskType,
            ServerWebExchange exchange) {
        ModelCatalogQuery query = buildQuery(
                exchange,
                false,
                validationMode,
                requireStreaming,
                requireToolCalling,
                requireStructuredOutput,
                requireVision,
                requireImageInput,
                minContextWindow,
                minOutputTokens,
                taskType);
        return ModelApiMapper.toModelsResponseDto(modelCatalogApplicationService.getAllModels(query));
    }

    /**
     * provider 维度查询复用相同能力过滤/校验参数，只额外保留强刷动态模型入口。
     */
    @GetMapping("/{provider}")
    public ModelsResponseDto getModelsByProvider(
            @PathVariable String provider,
            @RequestParam(defaultValue = "false") boolean forceRefresh,
            @RequestParam(name = "validation-mode", required = false) String validationMode,
            @RequestParam(name = "require-streaming", defaultValue = "false") boolean requireStreaming,
            @RequestParam(name = "require-tool-calling", defaultValue = "false") boolean requireToolCalling,
            @RequestParam(name = "require-structured-output", defaultValue = "false") boolean requireStructuredOutput,
            @RequestParam(name = "require-vision", defaultValue = "false") boolean requireVision,
            @RequestParam(name = "require-image-input", defaultValue = "false") boolean requireImageInput,
            @RequestParam(name = "min-context-window", required = false) Integer minContextWindow,
            @RequestParam(name = "min-output-tokens", required = false) Integer minOutputTokens,
            @RequestParam(name = "task-type", required = false) ModelTaskType taskType,
            ServerWebExchange exchange) {
        ModelCatalogQuery query = buildQuery(
                exchange,
                forceRefresh,
                validationMode,
                requireStreaming,
                requireToolCalling,
                requireStructuredOutput,
                requireVision,
                requireImageInput,
                minContextWindow,
                minOutputTokens,
                taskType);
        return ModelApiMapper.toModelsResponseDto(modelCatalogApplicationService.getModelsByProvider(provider, query));
    }

    /**
     * 把散落的 query 参数收口成统一查询对象，保持 controller 只负责接线。
     */
    private ModelCatalogQuery buildQuery(
            ServerWebExchange exchange,
            boolean forceRefresh,
            String validationMode,
            boolean requireStreaming,
            boolean requireToolCalling,
            boolean requireStructuredOutput,
            boolean requireVision,
            boolean requireImageInput,
            Integer minContextWindow,
            Integer minOutputTokens,
            ModelTaskType taskType) {
        ModelCapabilityRequirement requirement = ModelCapabilityRequirement.builder()
                .requiresStreaming(requireStreaming)
                .requiresToolCalling(requireToolCalling)
                .requiresStructuredOutput(requireStructuredOutput)
                .requiresVision(requireVision)
                .requiresImageInput(requireImageInput)
                .minContextWindow(minContextWindow)
                .minOutputTokens(minOutputTokens)
                .taskType(taskType)
                .build();
        return new ModelCatalogQuery(requestContextExtractor.extract(exchange), forceRefresh, validationMode, requirement);
    }
}
