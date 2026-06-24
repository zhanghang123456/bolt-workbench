package com.bolt.workbench.backend.modules.workspace.api.dto;

import java.util.Map;
import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class WorkspaceResponseDto {

    String workspaceId;
    Long currentRevision;
    Map<String, WorkspaceNodeDto> savedFiles;
}
