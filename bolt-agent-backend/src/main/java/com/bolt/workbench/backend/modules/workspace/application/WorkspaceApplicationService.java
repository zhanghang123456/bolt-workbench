package com.bolt.workbench.backend.modules.workspace.application;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.workspace.api.dto.WorkspaceFileRequestDto;
import com.bolt.workbench.backend.modules.workspace.api.dto.WorkspaceFileResponseDto;
import com.bolt.workbench.backend.modules.workspace.api.dto.WorkspaceNodeDto;
import com.bolt.workbench.backend.modules.workspace.api.dto.WorkspaceResponseDto;
import com.bolt.workbench.backend.modules.workspace.domain.Workspace;
import com.bolt.workbench.backend.modules.workspace.domain.WorkspaceRepository;
import com.bolt.workbench.backend.modules.workspace.domain.WorkspaceRevision;
import com.bolt.workbench.backend.modules.workspace.domain.WorkspaceRevisionRepository;
import com.bolt.workbench.backend.modules.workspace.infrastructure.storage.FilesystemWorkspaceStorage;
import com.bolt.workbench.backend.modules.workspace.infrastructure.storage.WorkspaceSnapshotResult;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class WorkspaceApplicationService {

    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceRevisionRepository workspaceRevisionRepository;
    private final FilesystemWorkspaceStorage workspaceStorage;
    private final DbTimeProvider dbTimeProvider;

    @Transactional(readOnly = true)
    public WorkspaceResponseDto getWorkspace(Long workspaceId) {
        Workspace workspace = requireWorkspace(workspaceId);
        return toWorkspaceResponse(workspace);
    }

    @Transactional(readOnly = true)
    public WorkspaceFileResponseDto getWorkspaceFile(Long workspaceId, String relativePath) {
        Workspace workspace = requireWorkspace(workspaceId);
        Path target = resolveExistingFile(workspace.getId(), relativePath);
        try {
            return WorkspaceFileResponseDto.builder()
                    .workspaceId(String.valueOf(workspace.getId()))
                    .path(relativePath)
                    .content(Files.readString(target, StandardCharsets.UTF_8))
                    .currentRevision(safeRevision(workspace))
                    .isBinary(false)
                    .build();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read workspace file", ex);
        }
    }

    @Transactional
    public WorkspaceFileResponseDto saveWorkspaceFile(Long workspaceId, WorkspaceFileRequestDto request) {
        Workspace workspace = requireWorkspace(workspaceId);
        String relativePath = requirePath(request == null ? null : request.getPath());
        Long expectedRevision = request == null ? null : firstNonNull(request.getCurrentRevision(), request.getRevision());
        Long currentRevision = safeRevision(workspace);
        if (expectedRevision != null && !expectedRevision.equals(currentRevision)) {
            throw new InvalidRequestException("workspace revision mismatch");
        }
        String content = request == null || request.getContent() == null ? "" : request.getContent();
        workspaceStorage.writeText(workspace.getId(), relativePath, content);
        Long nextRevision = persistRevision(workspace, relativePath, content);
        return WorkspaceFileResponseDto.builder()
                .workspaceId(String.valueOf(workspace.getId()))
                .path(relativePath)
                .content(content)
                .currentRevision(nextRevision)
                .isBinary(false)
                .build();
    }

    @Transactional(readOnly = true)
    public WorkspaceResponseDto getWorkspaceSnapshot(Long workspaceId) {
        Workspace workspace = requireWorkspace(workspaceId);
        return toWorkspaceResponse(workspace);
    }

    private Workspace requireWorkspace(Long workspaceId) {
        if (workspaceId == null) {
            throw new InvalidRequestException("workspaceId is required");
        }
        return workspaceRepository.findById(workspaceId)
                .orElseThrow(() -> new BizException(ErrorCodes.INVALID_REQUEST, "Workspace not found"));
    }

    private WorkspaceResponseDto toWorkspaceResponse(Workspace workspace) {
        return WorkspaceResponseDto.builder()
                .workspaceId(String.valueOf(workspace.getId()))
                .currentRevision(safeRevision(workspace))
                .savedFiles(readWorkspaceTree(workspace.getId()))
                .build();
    }

    private Map<String, WorkspaceNodeDto> readWorkspaceTree(Long workspaceId) {
        Path filesRoot = workspaceStorage.resolveWorkspaceFilesRoot(workspaceId);
        Map<String, WorkspaceNodeDto> savedFiles = new LinkedHashMap<>();
        if (!Files.exists(filesRoot)) {
            return savedFiles;
        }
        try (var stream = Files.walk(filesRoot)) {
            List<Path> paths = stream
                    .filter(path -> !path.equals(filesRoot))
                    .sorted()
                    .toList();
            for (Path path : paths) {
                String relativePath = filesRoot.relativize(path).toString().replace('\\', '/');
                if (Files.isDirectory(path)) {
                    savedFiles.put(relativePath, WorkspaceNodeDto.builder()
                            .type("folder")
                            .content(null)
                            .isBinary(false)
                            .isContentLoaded(false)
                            .build());
                    continue;
                }
                savedFiles.put(relativePath, WorkspaceNodeDto.builder()
                        .type("file")
                        .content(Files.readString(path, StandardCharsets.UTF_8))
                        .isBinary(false)
                        .isContentLoaded(true)
                        .build());
            }
            return savedFiles;
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read workspace tree", ex);
        }
    }

    private Path resolveExistingFile(Long workspaceId, String relativePath) {
        String safePath = requirePath(relativePath);
        Path target = workspaceStorage.resolveWorkspaceFilesRoot(workspaceId)
                .resolve(Path.of(safePath).normalize())
                .normalize();
        Path filesRoot = workspaceStorage.resolveWorkspaceFilesRoot(workspaceId);
        if (!target.startsWith(filesRoot) || !Files.exists(target) || Files.isDirectory(target)) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "Workspace file not found");
        }
        return target;
    }

    private String requirePath(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            throw new InvalidRequestException("path is required");
        }
        return relativePath.trim();
    }

    private Long persistRevision(Workspace workspace, String filePath, String content) {
        Long nextRevision = safeRevision(workspace) + 1L;
        WorkspaceSnapshotResult snapshotResult = workspaceStorage.snapshotRevision(workspace.getId(), nextRevision);
        OffsetDateTime now = dbTimeProvider.now();
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("filePath", filePath);
        summary.put("bytes", content.getBytes(StandardCharsets.UTF_8).length);
        summary.put("lines", countLines(content));
        appendSnapshotSummary(summary, snapshotResult);
        workspaceRevisionRepository.create(WorkspaceRevision.builder()
                .workspaceId(workspace.getId())
                .revisionNo(nextRevision)
                .summary(summary)
                .createdAt(now)
                .build());
        workspaceRepository.updateCurrentRevision(workspace.getId(), nextRevision, now);
        workspace.setCurrentRevisionNo(nextRevision);
        workspace.setUpdatedAt(now);
        return nextRevision;
    }

    private int countLines(String content) {
        if (content.isEmpty()) {
            return 0;
        }
        return content.split("\\R", -1).length;
    }

    private Long safeRevision(Workspace workspace) {
        return workspace.getCurrentRevisionNo() == null ? 0L : workspace.getCurrentRevisionNo();
    }

    private Long firstNonNull(Long first, Long second) {
        return first != null ? first : second;
    }

    private void appendSnapshotSummary(Map<String, Object> summary, WorkspaceSnapshotResult snapshotResult) {
        if (summary == null || snapshotResult == null) {
            return;
        }
        summary.put("snapshotScope", snapshotResult.getSnapshotScope());
        summary.put("copiedFileCount", snapshotResult.getCopiedFileCount());
        summary.put("skippedDirectoryCount", snapshotResult.getSkippedDirectoryCount());
        summary.put("skippedSpecialNodeCount", snapshotResult.getSkippedSpecialNodeCount());
        summary.put("skippedTopLevelPaths", snapshotResult.getSkippedTopLevelPaths());
    }
}
