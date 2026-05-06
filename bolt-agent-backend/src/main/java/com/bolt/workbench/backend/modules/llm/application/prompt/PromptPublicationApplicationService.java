package com.bolt.workbench.backend.modules.llm.application.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptBinding;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderSnapshot;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import java.util.List;
import java.util.Map;

public interface PromptPublicationApplicationService {

    List<PromptTemplate> listTemplates();

    PromptTemplateDetail getTemplateDetail(PromptTemplateId templateKey);

    PromptTemplateVersion createDraftVersion(CreateVersionCommand command);

    PromptTemplateVersion publishVersion(String versionId);

    PromptBinding upsertBinding(UpsertBindingCommand command);

    PromptBinding disableBinding(String bindingId);

    List<PromptRenderSnapshot> findSnapshotsByRunId(String runId);

    record PromptTemplateDetail(
            PromptTemplate template,
            PromptTemplateId storageId,
            List<PromptTemplateVersion> versions,
            List<PromptBinding> bindings) {
    }

    record CreateVersionCommand(
            PromptTemplateId templateKey,
            PromptTemplateType templateType,
            String versionName,
            String content,
            Map<String, Object> variableSchema,
            Map<String, Object> outputContract,
            String changeNote,
            String createdBy) {
    }

    record UpsertBindingCommand(
            String bindingId,
            PromptTemplateId templateKey,
            String versionId,
            String chatMode,
            String providerPattern,
            String modelPattern,
            String locale,
            String environment,
            String featureFlag,
            Integer priority,
            Integer rolloutPercentage) {
    }
}
