package com.bolt.workbench.backend.modules.workspace.api.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class WorkspaceNodeDto {

    String type;
    String content;
    @JsonProperty("isBinary")
    boolean isBinary;
    @JsonProperty("isContentLoaded")
    boolean isContentLoaded;
}
