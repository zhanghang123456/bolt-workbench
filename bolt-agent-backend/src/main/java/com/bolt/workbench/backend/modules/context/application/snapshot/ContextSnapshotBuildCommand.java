package com.bolt.workbench.backend.modules.context.application.snapshot;

import com.bolt.workbench.backend.modules.context.application.ChatSummaryResult;
import com.bolt.workbench.backend.modules.context.application.ContextPreparationCommand;
import com.bolt.workbench.backend.modules.context.application.ContextUsage;
import com.bolt.workbench.backend.modules.context.application.FileContextSelectionResult;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextInputFingerprint;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextPreparationTrace;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotPolicy;
import lombok.Builder;
import lombok.Value;

/**
 * 汇总 snapshot 构建所需输入，避免 assembler 直接依赖 application service 局部变量。
 */
@Value
@Builder
public class ContextSnapshotBuildCommand {

    ContextPreparationCommand preparationCommand;
    ChatSummaryResult summaryResult;
    FileContextSelectionResult fileSelectionResult;
    String contextBuffer;
    ContextUsage usage;
    ContextPreparationTrace trace;
    ContextInputFingerprint fingerprint;
    ContextSnapshotPolicy policy;
    String contextPolicyVersion;
    String summaryPromptTemplateId;
    String summaryPromptTemplateVersion;
    String selectorPromptTemplateId;
    String selectorPromptTemplateVersion;
    String ignoredPathPolicyVersion;
    String lockedFilePolicyVersion;
}
