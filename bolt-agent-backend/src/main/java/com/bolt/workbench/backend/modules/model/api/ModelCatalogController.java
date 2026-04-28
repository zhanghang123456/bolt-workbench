package com.bolt.workbench.backend.modules.model.api;

import com.bolt.workbench.backend.infrastructure.web.RequestContextExtractor;
import com.bolt.workbench.backend.modules.model.application.ModelCatalogApplicationService;
import com.bolt.workbench.backend.modules.model.application.ModelCatalogQuery;
import com.bolt.workbench.backend.modules.model.api.dto.response.ModelsResponseDto;
import com.bolt.workbench.backend.modules.model.api.mapper.ModelApiMapper;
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

    @GetMapping
    public ModelsResponseDto getModels(ServerWebExchange exchange) {
        ModelCatalogQuery query = new ModelCatalogQuery(requestContextExtractor.extract(exchange), false);
        return ModelApiMapper.toModelsResponseDto(modelCatalogApplicationService.getAllModels(query));
    }

    @GetMapping("/{provider}")
    public ModelsResponseDto getModelsByProvider(
            @PathVariable String provider,
            @RequestParam(defaultValue = "false") boolean forceRefresh,
            ServerWebExchange exchange) {
        ModelCatalogQuery query = new ModelCatalogQuery(requestContextExtractor.extract(exchange), forceRefresh);
        return ModelApiMapper.toModelsResponseDto(modelCatalogApplicationService.getModelsByProvider(provider, query));
    }
}
