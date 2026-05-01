package com.bolt.workbench.backend.modules.context.application;

import com.bolt.workbench.backend.modules.context.contract.dto.ChatSummaryAnnotationDto;
import com.bolt.workbench.backend.modules.context.contract.dto.CodeContextAnnotationDto;
import com.bolt.workbench.backend.modules.context.contract.dto.ContextPreparationMetadataDto;
import com.bolt.workbench.backend.modules.context.domain.ChatContextSummary;
import com.bolt.workbench.backend.modules.context.domain.CodeContextBuffer;
import com.bolt.workbench.backend.modules.context.domain.ContextMessage;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFile;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 汇总 Context 模块对 1.5 Chat 所需的全部产出，避免上游再手动拼接多个子服务结果。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ContextPreparationResult {

    private boolean enabled;
    private List<ContextMessage> sanitizedMessages;
    private ChatContextSummary recoveredChatSummary;
    private CodeContextBuffer recoveredCodeContextBuffer;
    private String generatedSummary;
    private List<WorkspaceFile> selectedFiles;
    private List<String> selectedRelativePaths;
    private String contextBuffer;
    private ChatSummaryAnnotationDto chatSummaryAnnotation;
    private CodeContextAnnotationDto codeContextAnnotation;
    private ContextUsage usage;
    private ContextPreparationMetadataDto metadata;
}
