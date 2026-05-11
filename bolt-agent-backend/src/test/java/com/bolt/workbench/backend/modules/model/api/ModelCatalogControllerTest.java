package com.bolt.workbench.backend.modules.model.api;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.infrastructure.web.GlobalExceptionHandler;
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

import static com.bolt.workbench.backend.common.exception.BizGuards.details;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;

class ModelCatalogControllerTest {

    /**
     * 验证 controller 返回体仍以 `modelList` 开头，旧字段继续存在且 capability 仅为附加字段。
     */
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

    /**
     * 验证 provider 路由会把 forceRefresh 与新增校验参数一起收口到查询对象。
     */
    @Test
    void shouldPassForceRefreshAndValidationOptionsToProviderRouteQuery() {
        ModelCatalogApplicationService service = Mockito.mock(ModelCatalogApplicationService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        Mockito.when(extractor.extract(any())).thenReturn(new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of()));
        Mockito.when(service.getModelsByProvider(Mockito.eq("OpenAI"), any())).thenReturn(sampleResult());

        WebTestClient client = WebTestClient.bindToController(new ModelCatalogController(service, extractor)).build();

        client.get()
                .uri("/api/models/OpenAI?forceRefresh=true&validation-mode=warn&require-tool-calling=true")
                .exchange()
                .expectStatus().isOk();

        ArgumentCaptor<ModelCatalogQuery> captor = ArgumentCaptor.forClass(ModelCatalogQuery.class);
        Mockito.verify(service).getModelsByProvider(Mockito.eq("OpenAI"), captor.capture());
        assertTrue(captor.getValue().isForceRefresh());
        assertEquals("warn", captor.getValue().getValidationMode());
        assertTrue(captor.getValue().getCapabilityRequirement().isRequiresToolCalling());
    }

    /**
     * 验证 strict 模式的能力违例会走统一错误结构，而不是在 controller 内吞掉异常。
     */
    @Test
    void shouldReturnUnifiedErrorEnvelopeWhenStrictValidationFails() {
        ModelCatalogApplicationService service = Mockito.mock(ModelCatalogApplicationService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        Mockito.when(extractor.extract(any())).thenReturn(new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of()));
        Mockito.when(service.getAllModels(any())).thenThrow(new BizException(
                "MODEL_CAPABILITY_VIOLATION",
                "Model capability requirement not satisfied",
                details("scope", "all")));

        WebTestClient client = WebTestClient.bindToController(new ModelCatalogController(service, extractor))
                .controllerAdvice(new GlobalExceptionHandler())
                .build();

        client.get()
                .uri("/api/models?validation-mode=strict&require-tool-calling=true")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.code").isEqualTo("MODEL_CAPABILITY_VIOLATION")
                .jsonPath("$.message").isEqualTo("Model capability requirement not satisfied")
                .jsonPath("$.error").isEqualTo(true)
                .jsonPath("$.statusCode").isEqualTo(400);
    }

    /**
     * 构造最小兼容目录结果，避免 controller 测试依赖 application 细节。
     */
    private ModelListResult sampleResult() {
        ModelInfo modelInfo = new ModelInfo("gpt-4.1", "GPT-4.1", "OpenAI", 128000, 16384);
        ProviderInfo providerInfo = new ProviderInfo("OpenAI", List.of(modelInfo), "https://platform.openai.com/api-keys", "Get API Key", "openai");
        return new ModelListResult(List.of(modelInfo), List.of(providerInfo), providerInfo);
    }
}
