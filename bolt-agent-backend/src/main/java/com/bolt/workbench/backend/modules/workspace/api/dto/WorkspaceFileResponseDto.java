package com.bolt.workbench.backend.modules.workspace.api.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class WorkspaceFileResponseDto {

    String workspaceId;
    String path;
    String content;
    Long currentRevision;
    @JsonProperty("isBinary")
    boolean isBinary;
}
