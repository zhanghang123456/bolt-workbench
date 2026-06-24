package com.bolt.workbench.backend.modules.workspace.api.dto;

import lombok.Data;

@Data
public class WorkspaceFileRequestDto {

    private String path;
    private String content;
    private Long revision;
    private Long currentRevision;
}
