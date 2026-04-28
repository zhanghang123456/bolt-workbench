package com.bolt.workbench.backend.modules.model.api;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.infrastructure.web.RequestContextExtractor;
import com.bolt.workbench.backend.modules.model.application.ModelCatalogApplicationService;
import com.bolt.workbench.backend.modules.model.application.ModelCatalogQuery;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelListResult;
import com.bolt.workbench.backend.modules.model.domain.ProviderInfo;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;

class ModelCatalogControllerTest {

    @Test
    void shouldReturnBoltCompatibleJsonStructureForAllModels() {
        ModelCatalogApplicationService service = Mockito.mock(ModelCatalogApplicationService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        Mockito.when(extractor.extract(any())).thenReturn(new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of()));
        Mockito.when(service.getAllModels(any())).thenReturn(sampleResult());

        WebTestClient client = WebTestClient.bindToController(new ModelCatalogController(service, extractor)).build();

        String body = client.get()
                .uri("/api/models")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertTrue(body.startsWith("{\"modelList\":"));
        assertTrue(body.contains("\"providers\""));
        assertTrue(body.contains("\"defaultProvider\""));
        assertTrue(body.contains("\"maxCompletionTokens\":16384"));
    }

    @Test
    void shouldPassForceRefreshToProviderRouteQuery() {
        ModelCatalogApplicationService service = Mockito.mock(ModelCatalogApplicationService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        Mockito.when(extractor.extract(any())).thenReturn(new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of()));
        Mockito.when(service.getModelsByProvider(Mockito.eq("OpenAI"), any())).thenReturn(sampleResult());

        WebTestClient client = WebTestClient.bindToController(new ModelCatalogController(service, extractor)).build();

        client.get()
                .uri("/api/models/OpenAI?forceRefresh=true")
                .exchange()
                .expectStatus().isOk();

        ArgumentCaptor<ModelCatalogQuery> captor = ArgumentCaptor.forClass(ModelCatalogQuery.class);
        Mockito.verify(service).getModelsByProvider(Mockito.eq("OpenAI"), captor.capture());
        assertTrue(captor.getValue().isForceRefresh());
    }

    private ModelListResult sampleResult() {
        ModelInfo modelInfo = new ModelInfo("gpt-4.1", "GPT-4.1", "OpenAI", 128000, 16384);
        ProviderInfo providerInfo = new ProviderInfo("OpenAI", List.of(modelInfo), "https://platform.openai.com/api-keys", "Get API Key", "openai");
        return new ModelListResult(List.of(modelInfo), List.of(providerInfo), providerInfo);
    }
}
