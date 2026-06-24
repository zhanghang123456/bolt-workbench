package com.bolt.workbench.backend.modules.workspace.infrastructure.runtime.docker;

import com.bolt.workbench.backend.modules.workspace.application.runtime.WorkspaceCommandExecutor;
import com.bolt.workbench.backend.modules.workspace.application.runtime.WorkspaceCommandRequest;
import com.bolt.workbench.backend.modules.workspace.application.runtime.WorkspaceCommandResult;
import com.bolt.workbench.backend.modules.workspace.domain.Workspace;
import com.bolt.workbench.backend.modules.workspace.domain.WorkspaceRepository;
import com.bolt.workbench.backend.modules.workspace.domain.WorkspaceRevision;
import com.bolt.workbench.backend.modules.workspace.domain.WorkspaceRevisionRepository;
import com.bolt.workbench.backend.modules.workspace.infrastructure.runtime.policy.BashCommandPolicy;
import com.bolt.workbench.backend.modules.workspace.infrastructure.storage.FilesystemWorkspaceStorage;
import com.bolt.workbench.backend.modules.workspace.infrastructure.storage.WorkspaceSnapshotResult;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 使用 rootless Docker/Podman CLI 执行 workspace 前台短命令。
 */
@Component
public class DockerWorkspaceCommandExecutor implements WorkspaceCommandExecutor {

    private static final Logger log = LoggerFactory.getLogger(DockerWorkspaceCommandExecutor.class);
    private static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(2);
    private static final String DEFAULT_IMAGE = "node:20-bookworm-slim";
    private static final int OUTPUT_TAIL_LIMIT = 4000;
    private static final String CONTAINER_WORKDIR = "/workspace";

    private final FilesystemWorkspaceStorage workspaceStorage;
    private final BashCommandPolicy bashCommandPolicy;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceRevisionRepository workspaceRevisionRepository;
    private final Map<String, Process> activeProcesses = new ConcurrentHashMap<>();

    public DockerWorkspaceCommandExecutor(
            FilesystemWorkspaceStorage workspaceStorage,
            BashCommandPolicy bashCommandPolicy,
            WorkspaceRepository workspaceRepository,
            WorkspaceRevisionRepository workspaceRevisionRepository) {
        this.workspaceStorage = workspaceStorage;
        this.bashCommandPolicy = bashCommandPolicy;
        this.workspaceRepository = workspaceRepository;
        this.workspaceRevisionRepository = workspaceRevisionRepository;
    }

    @Override
    public WorkspaceCommandResult execute(WorkspaceCommandRequest request) {
        BashCommandPolicy.CommandPolicyDecision decision = bashCommandPolicy.validate(request);
        Path workspaceRoot = workspaceStorage.resolveWorkspaceFilesRoot(request.getWorkspaceId());
        Duration timeout = request.getTimeout() == null || request.getTimeout().isNegative() || request.getTimeout().isZero()
                ? DEFAULT_TIMEOUT
                : request.getTimeout();
        Instant startedAt = Instant.now();
        List<String> command = buildContainerCommand(workspaceRoot, decision);
        Process process = null;
        try {
            Files.createDirectories(workspaceRoot);
            process = new ProcessBuilder(command)
                    .directory(workspaceRoot.toFile())
                    .redirectErrorStream(false)
                    .start();
            activeProcesses.put(request.getCommandId(), process);
            boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                WorkspaceCommandResult result = buildResult(request, decision.normalizedCommand(), 124, "", "Command timed out", startedAt);
                return persistRevisionSummary(result);
            }
            String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
            WorkspaceCommandResult result = buildResult(
                    request,
                    decision.normalizedCommand(),
                    process.exitValue(),
                    stdout,
                    stderr,
                    startedAt);
            return persistRevisionSummary(result);
        } catch (IOException ex) {
            WorkspaceCommandResult result = buildResult(request, decision.normalizedCommand(), 127, "", ex.getMessage(), startedAt);
            return persistRevisionSummary(result);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            WorkspaceCommandResult result = buildResult(request, decision.normalizedCommand(), 130, "", "Command interrupted", startedAt);
            return persistRevisionSummary(result);
        } finally {
            activeProcesses.remove(request.getCommandId());
            if (process != null) {
                process.destroy();
            }
        }
    }

    @Override
    public void cancel(String commandId) {
        if (commandId == null || commandId.isBlank()) {
            return;
        }
        Process process = activeProcesses.remove(commandId);
        if (process != null) {
            process.destroyForcibly();
        }
    }

    private List<String> buildContainerCommand(Path workspaceRoot, BashCommandPolicy.CommandPolicyDecision decision) {
        List<String> command = new ArrayList<>();
        command.add(resolveContainerRuntime());
        command.add("run");
        command.add("--rm");
        command.add("--workdir");
        command.add(CONTAINER_WORKDIR);
        command.add("--volume");
        command.add(workspaceRoot.toAbsolutePath().normalize() + ":" + CONTAINER_WORKDIR);
        command.add("--network");
        command.add(decision.networkAllowed() ? "bridge" : "none");
        command.add("--cpus");
        command.add("1");
        command.add("--memory");
        command.add("1g");
        command.add(DEFAULT_IMAGE);
        command.add("sh");
        command.add("-lc");
        command.add(decision.normalizedCommand());
        return command;
    }

    private String resolveContainerRuntime() {
        return "docker";
    }

    private WorkspaceCommandResult buildResult(
            WorkspaceCommandRequest request,
            String normalizedCommand,
            int exitCode,
            String stdout,
            String stderr,
            Instant startedAt) {
        return WorkspaceCommandResult.builder()
                .workspaceId(request.getWorkspaceId())
                .commandId(request.getCommandId())
                .command(normalizedCommand)
                .exitCode(exitCode)
                .stdoutTail(tail(stdout))
                .stderrTail(tail(stderr))
                .durationMs(Duration.between(startedAt, Instant.now()).toMillis())
                .revisionPersisted(Boolean.FALSE)
                .build();
    }

    private String tail(String text) {
        if (text == null || text.isBlank()) {
            return text == null ? "" : text;
        }
        if (text.length() <= OUTPUT_TAIL_LIMIT) {
            return text;
        }
        return text.substring(text.length() - OUTPUT_TAIL_LIMIT);
    }

    private WorkspaceCommandResult persistRevisionSummary(WorkspaceCommandResult result) {
        if (result == null || result.getWorkspaceId() == null) {
            return result;
        }
        Workspace workspace = workspaceRepository.findById(result.getWorkspaceId()).orElse(null);
        if (workspace == null) {
            return result;
        }
        long nextRevisionNo = (workspace.getCurrentRevisionNo() == null ? 0L : workspace.getCurrentRevisionNo()) + 1L;
        try {
            WorkspaceSnapshotResult snapshotResult = workspaceStorage.snapshotRevision(result.getWorkspaceId(), nextRevisionNo);
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("commandId", result.getCommandId());
            summary.put("command", result.getCommand());
            summary.put("exitCode", result.getExitCode());
            summary.put("stdoutTail", result.getStdoutTail());
            summary.put("stderrTail", result.getStderrTail());
            summary.put("durationMs", result.getDurationMs());
            summary.put("revisionNo", nextRevisionNo);
            appendSnapshotSummary(summary, snapshotResult);
            workspaceRevisionRepository.create(WorkspaceRevision.builder()
                    .workspaceId(result.getWorkspaceId())
                    .revisionNo(nextRevisionNo)
                    .summary(summary)
                    .build());
            workspaceRepository.updateCurrentRevision(result.getWorkspaceId(), nextRevisionNo, null);
            return result.toBuilder()
                    .revisionPersisted(Boolean.TRUE)
                    .revisionWarning(null)
                    .build();
        } catch (Exception ex) {
            log.warn(
                    "Workspace revision summary persistence failed, keeping command result. workspaceId={} commandId={}",
                    result.getWorkspaceId(),
                    result.getCommandId(),
                    ex);
            return result.toBuilder()
                    .revisionPersisted(Boolean.FALSE)
                    .revisionWarning(ex.getMessage() == null ? "workspace revision persistence failed" : ex.getMessage())
                    .build();
        }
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
