package com.bolt.workbench.backend.modules.llm.api.dto.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptBinding;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderSnapshot;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import java.util.List;

public final class PromptAdminDtos {

    private PromptAdminDtos() {
    }

    public record TemplateListResponse(List<PromptTemplate> templates) {
    }

    public record TemplateDetailResponse(
            PromptTemplate template,
            PromptTemplateId storageId,
            List<PromptTemplateVersion> versions,
            List<PromptBinding> bindings) {
    }

    public record VersionResponse(PromptTemplateVersion version) {
    }

    public record BindingResponse(PromptBinding binding) {
    }

    public record SnapshotListResponse(List<PromptRenderSnapshot> snapshots) {
    }
}
