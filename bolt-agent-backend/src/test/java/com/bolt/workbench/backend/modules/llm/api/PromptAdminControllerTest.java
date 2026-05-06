package com.bolt.workbench.backend.modules.llm.api;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.flag.FeatureFlagService;
import com.bolt.workbench.backend.infrastructure.web.GlobalExceptionHandler;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptPublicationApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import com.bolt.workbench.backend.modules.llm.domain.PromptVersionStatus;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

class PromptAdminControllerTest {

    @Test
    void shouldRejectAdminApiWhenFeatureFlagDisabledByDefault() {
        PromptPublicationApplicationService service = mock(PromptPublicationApplicationService.class);
        FeatureFlagService flags = mock(FeatureFlagService.class);
        when(flags.usePromptAdmin()).thenReturn(false);
        WebTestClient client = client(service, flags);

        String body = client.get()
                .uri("/api/internal/admin/prompts")
                .exchange()
                .expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertTrue(body.contains(ErrorCodes.PROMPT_ADMIN_DISABLED));
        verify(service, never()).listTemplates();
    }

    @Test
    void shouldCreateDraftVersionThroughPublicationService() {
        PromptPublicationApplicationService service = mock(PromptPublicationApplicationService.class);
        FeatureFlagService flags = mock(FeatureFlagService.class);
        when(flags.usePromptAdmin()).thenReturn(true);
        when(service.createDraftVersion(any())).thenReturn(PromptTemplateVersion.builder()
                .id("v1")
                .templateId(PromptTemplateId.of("1001"))
                .versionName("draft")
                .status(PromptVersionStatus.DRAFT)
                .build());
        WebTestClient client = client(service, flags);

        String body = client.post()
                .uri("/api/internal/admin/prompts/chat.main.system/versions")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "templateType": "CHAT_SYSTEM",
                          "versionName": "draft",
                          "content": "system prompt"
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertTrue(body.contains("\"status\":\"DRAFT\""));
        verify(service).createDraftVersion(any());
    }

    @Test
    void shouldListTemplatesOnInternalAdminPathOnlyWhenEnabled() {
        PromptPublicationApplicationService service = mock(PromptPublicationApplicationService.class);
        FeatureFlagService flags = mock(FeatureFlagService.class);
        when(flags.usePromptAdmin()).thenReturn(true);
        when(service.listTemplates()).thenReturn(List.of(new PromptTemplate(
                PromptTemplateId.of("chat.main.system"),
                PromptTemplateType.CHAT_SYSTEM,
                null,
                "admin")));
        WebTestClient client = client(service, flags);

        String body = client.get()
                .uri("/api/internal/admin/prompts")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertTrue(body.contains("chat.main.system"));
        verify(service).listTemplates();
    }

    private WebTestClient client(PromptPublicationApplicationService service, FeatureFlagService flags) {
        return WebTestClient.bindToController(new PromptAdminController(service, flags))
                .controllerAdvice(new GlobalExceptionHandler())
                .build();
    }
}
