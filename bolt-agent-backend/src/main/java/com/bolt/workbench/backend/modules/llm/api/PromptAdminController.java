package com.bolt.workbench.backend.modules.llm.api;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.common.flag.FeatureFlagService;
import com.bolt.workbench.backend.modules.llm.api.dto.prompt.PromptAdminCreateVersionRequestDto;
import com.bolt.workbench.backend.modules.llm.api.dto.prompt.PromptAdminDtos.BindingResponse;
import com.bolt.workbench.backend.modules.llm.api.dto.prompt.PromptAdminDtos.SnapshotListResponse;
import com.bolt.workbench.backend.modules.llm.api.dto.prompt.PromptAdminDtos.TemplateDetailResponse;
import com.bolt.workbench.backend.modules.llm.api.dto.prompt.PromptAdminDtos.TemplateListResponse;
import com.bolt.workbench.backend.modules.llm.api.dto.prompt.PromptAdminDtos.VersionResponse;
import com.bolt.workbench.backend.modules.llm.api.dto.prompt.PromptAdminUpsertBindingRequestDto;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptPublicationApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Prompt 管理接口。仅位于 internal/admin 路径，并受 feature flag 保护。
 */
@RestController
@RequestMapping("/api/internal/admin/prompts")
@RequiredArgsConstructor
public class PromptAdminController {

    private final PromptPublicationApplicationService publicationService;
    private final FeatureFlagService featureFlagService;

    @GetMapping
    public TemplateListResponse listTemplates() {
        assertEnabled();
        return new TemplateListResponse(publicationService.listTemplates());
    }

    @GetMapping("/{templateKey}")
    public TemplateDetailResponse getTemplateDetail(@PathVariable String templateKey) {
        assertEnabled();
        PromptPublicationApplicationService.PromptTemplateDetail detail =
                publicationService.getTemplateDetail(PromptTemplateId.of(templateKey));
        return new TemplateDetailResponse(detail.template(), detail.storageId(), detail.versions(), detail.bindings());
    }

    @PostMapping("/{templateKey}/versions")
    public VersionResponse createVersion(
            @PathVariable String templateKey,
            @RequestBody PromptAdminCreateVersionRequestDto request) {
        assertEnabled();
        return new VersionResponse(publicationService.createDraftVersion(
                new PromptPublicationApplicationService.CreateVersionCommand(
                        PromptTemplateId.of(templateKey),
                        request.templateType(),
                        request.versionName(),
                        request.content(),
                        request.variableSchema(),
                        request.outputContract(),
                        request.changeNote(),
                        request.createdBy())));
    }

    @PostMapping("/versions/{versionId}/publish")
    public VersionResponse publishVersion(@PathVariable String versionId) {
        assertEnabled();
        return new VersionResponse(publicationService.publishVersion(versionId));
    }

    @PutMapping("/{templateKey}/bindings")
    public BindingResponse upsertBinding(
            @PathVariable String templateKey,
            @RequestBody PromptAdminUpsertBindingRequestDto request) {
        assertEnabled();
        return new BindingResponse(publicationService.upsertBinding(
                new PromptPublicationApplicationService.UpsertBindingCommand(
                        request.bindingId(),
                        PromptTemplateId.of(templateKey),
                        request.versionId(),
                        request.chatMode(),
                        request.providerPattern(),
                        request.modelPattern(),
                        request.locale(),
                        request.environment(),
                        request.featureFlag(),
                        request.priority(),
                        request.rolloutPercentage())));
    }

    @PostMapping("/bindings/{bindingId}/disable")
    public BindingResponse disableBinding(@PathVariable String bindingId) {
        assertEnabled();
        return new BindingResponse(publicationService.disableBinding(bindingId));
    }

    @GetMapping("/snapshots/run/{runId}")
    public SnapshotListResponse getSnapshotsByRunId(@PathVariable String runId) {
        assertEnabled();
        return new SnapshotListResponse(publicationService.findSnapshotsByRunId(runId));
    }

    private void assertEnabled() {
        if (!featureFlagService.usePromptAdmin()) {
            throw new BizException(ErrorCodes.PROMPT_ADMIN_DISABLED, "Prompt admin API is disabled");
        }
    }
}
