package com.bolt.workbench.backend.modules.workspace.api;

import com.bolt.workbench.backend.modules.workspace.api.dto.WorkspaceFileRequestDto;
import com.bolt.workbench.backend.modules.workspace.api.dto.WorkspaceFileResponseDto;
import com.bolt.workbench.backend.modules.workspace.api.dto.WorkspaceResponseDto;
import com.bolt.workbench.backend.modules.workspace.application.WorkspaceApplicationService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/workspaces")
@RequiredArgsConstructor
public class WorkspaceController {

    private final WorkspaceApplicationService workspaceApplicationService;

    @GetMapping("/{workspaceId}")
    public WorkspaceResponseDto getWorkspace(@PathVariable Long workspaceId) {
        return workspaceApplicationService.getWorkspace(workspaceId);
    }

    @GetMapping("/{workspaceId}/files")
    public WorkspaceFileResponseDto getWorkspaceFile(
            @PathVariable Long workspaceId,
            @RequestParam("path") String path) {
        return workspaceApplicationService.getWorkspaceFile(workspaceId, path);
    }

    @PutMapping("/{workspaceId}/files")
    public WorkspaceFileResponseDto saveWorkspaceFile(
            @PathVariable Long workspaceId,
            @RequestBody WorkspaceFileRequestDto request) {
        return workspaceApplicationService.saveWorkspaceFile(workspaceId, request);
    }

    @GetMapping("/{workspaceId}/snapshot")
    public WorkspaceResponseDto getWorkspaceSnapshot(@PathVariable Long workspaceId) {
        return workspaceApplicationService.getWorkspaceSnapshot(workspaceId);
    }
}
