package com.bolt.workbench.backend.modules.workspace.infrastructure.storage;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.modules.workspace.infrastructure.config.WorkspaceProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 基于本地文件系统的 workspace 存储实现，所有路径都强制绑定在 workspace 根目录内。
 */
@Component
@RequiredArgsConstructor
public class FilesystemWorkspaceStorage {

    private static final String FILES_DIR = "files";
    private static final String REVISIONS_DIR = "revisions";
    private static final Set<String> SOURCE_ONLY_SKIPPED_DIRECTORIES = Set.of(
            "node_modules",
            "dist",
            "build",
            "target",
            "coverage",
            ".next",
            ".nuxt",
            ".svelte-kit",
            ".turbo",
            ".cache",
            ".vite",
            ".parcel-cache",
            ".gradle",
            "tmp",
            "temp",
            "logs");

    private final WorkspaceProperties workspaceProperties;

    public Path resolveWorkspaceRoot(Long workspaceId) {
        if (workspaceId == null) {
            throw new InvalidRequestException("workspaceId is required");
        }
        Path storageRoot = normalizeAbsolute(workspaceProperties.getStorage().getRoot());
        Path workspaceRoot = storageRoot.resolve(String.valueOf(workspaceId)).normalize();
        ensureWithinRoot(storageRoot, workspaceRoot);
        return workspaceRoot;
    }

    public Path resolveWorkspaceFilesRoot(Long workspaceId) {
        Path workspaceRoot = resolveWorkspaceRoot(workspaceId);
        Path filesRoot = workspaceRoot.resolve(FILES_DIR).normalize();
        ensureWithinRoot(workspaceRoot, filesRoot);
        return filesRoot;
    }

    public Path resolveWorkspaceRevisionRoot(Long workspaceId, Long revisionNo) {
        if (revisionNo == null || revisionNo < 0) {
            throw new InvalidRequestException("revisionNo must be >= 0");
        }
        Path workspaceRoot = resolveWorkspaceRoot(workspaceId);
        Path revisionRoot = workspaceRoot.resolve(REVISIONS_DIR).resolve(String.valueOf(revisionNo)).normalize();
        ensureWithinRoot(workspaceRoot, revisionRoot);
        return revisionRoot;
    }

    public String readText(Long workspaceId, String relativePath) {
        try {
            return Files.readString(resolveFile(workspaceId, relativePath), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read workspace file", ex);
        }
    }

    public void writeText(Long workspaceId, String relativePath, String content) {
        try {
            Path target = resolveFile(workspaceId, relativePath);
            Files.createDirectories(target.getParent());
            Files.writeString(target, content == null ? "" : content, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to write workspace file", ex);
        }
    }

    public void delete(Long workspaceId, String relativePath) {
        try {
            Files.deleteIfExists(resolveFile(workspaceId, relativePath));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to delete workspace file", ex);
        }
    }

    public List<String> listRelativePaths(Long workspaceId, String relativeDirectory) {
        Path directory = resolveDirectory(workspaceId, relativeDirectory);
        if (!Files.exists(directory)) {
            return List.of();
        }
        try (Stream<Path> stream = Files.walk(directory)) {
            return stream
                    .filter(path -> !path.equals(directory))
                    .sorted()
                    .map(directory::relativize)
                    .map(path -> path.toString().replace('\\', '/'))
                    .toList();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to list workspace files", ex);
        }
    }

    public List<String> search(Long workspaceId, String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        Path filesRoot = resolveWorkspaceFilesRoot(workspaceId);
        if (!Files.exists(filesRoot)) {
            return List.of();
        }
        String normalizedQuery = query.trim().toLowerCase(java.util.Locale.ROOT);
        try (Stream<Path> stream = Files.walk(filesRoot)) {
            return stream
                    .filter(Files::isRegularFile)
                    .map(filesRoot::relativize)
                    .map(path -> path.toString().replace('\\', '/'))
                    .filter(path -> path.toLowerCase(java.util.Locale.ROOT).contains(normalizedQuery))
                    .sorted()
                    .toList();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to search workspace files", ex);
        }
    }

    public WorkspaceSnapshotResult snapshotRevision(Long workspaceId, Long revisionNo) {
        Path sourceRoot = resolveWorkspaceFilesRoot(workspaceId);
        Path revisionRoot = resolveWorkspaceRevisionRoot(workspaceId, revisionNo);
        try {
            if (Files.exists(revisionRoot)) {
                deleteTree(revisionRoot);
            }
            if (!Files.exists(sourceRoot)) {
                Files.createDirectories(revisionRoot);
                return WorkspaceSnapshotResult.builder()
                        .snapshotScope(WorkspaceSnapshotResult.SOURCE_ONLY_SCOPE)
                        .copiedFileCount(0)
                        .skippedDirectoryCount(0)
                        .skippedSpecialNodeCount(0)
                        .skippedTopLevelPaths(List.of())
                        .build();
            }
            Files.createDirectories(revisionRoot);
            SnapshotAccumulator accumulator = new SnapshotAccumulator();
            Files.walkFileTree(sourceRoot, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                    if (dir.equals(sourceRoot)) {
                        return FileVisitResult.CONTINUE;
                    }
                    Path relativePath = sourceRoot.relativize(dir);
                    if (shouldSkipDirectory(relativePath)) {
                        accumulator.recordSkippedDirectory(relativePath);
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    if (isSpecialNode(attrs)) {
                        accumulator.recordSkippedSpecialNode(relativePath);
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    createSnapshotDirectory(relativePath, revisionRoot);
                    return FileVisitResult.CONTINUE;
                }
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Path relativePath = sourceRoot.relativize(file);
                    if (shouldSkipDirectory(relativePath)) {
                        accumulator.recordSkippedDirectory(relativePath);
                        return FileVisitResult.CONTINUE;
                    }
                    if (!attrs.isRegularFile() || isSpecialNode(attrs)) {
                        accumulator.recordSkippedSpecialNode(relativePath);
                        return FileVisitResult.CONTINUE;
                    }
                    Path target = revisionRoot.resolve(relativePath.toString()).normalize();
                    ensureWithinRoot(revisionRoot, target);
                    Files.createDirectories(target.getParent());
                    Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
                    accumulator.recordCopiedFile();
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException ex) throws IOException {
                    Path relativePath = safeRelativePath(sourceRoot, file);
                    if (relativePath != null && isPotentiallySpecialNode(file)) {
                        accumulator.recordSkippedSpecialNode(relativePath);
                        return FileVisitResult.CONTINUE;
                    }
                    throw ex;
                }
            });
            return accumulator.toResult();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to snapshot workspace revision", ex);
        }
    }

    private Path resolveFile(Long workspaceId, String relativePath) {
        Path filesRoot = resolveWorkspaceFilesRoot(workspaceId);
        Path resolved = filesRoot.resolve(normalizeRelative(relativePath)).normalize();
        ensureWithinRoot(filesRoot, resolved);
        return resolved;
    }

    private Path resolveDirectory(Long workspaceId, String relativeDirectory) {
        Path filesRoot = resolveWorkspaceFilesRoot(workspaceId);
        Path resolved = relativeDirectory == null || relativeDirectory.isBlank()
                ? filesRoot
                : filesRoot.resolve(normalizeRelative(relativeDirectory)).normalize();
        ensureWithinRoot(filesRoot, resolved);
        return resolved;
    }

    private Path normalizeRelative(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            throw new InvalidRequestException("relativePath must not be blank");
        }
        Path candidate = Path.of(relativePath).normalize();
        if (candidate.isAbsolute() || candidate.startsWith("..")) {
            throw new InvalidRequestException("relativePath must stay inside the workspace root");
        }
        return candidate;
    }

    private Path normalizeAbsolute(Path path) {
        if (path == null) {
            throw new InvalidRequestException("workspace storage root is not configured");
        }
        return path.toAbsolutePath().normalize();
    }

    private void ensureWithinRoot(Path root, Path candidate) {
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path normalizedCandidate = candidate.toAbsolutePath().normalize();
        if (!normalizedCandidate.startsWith(normalizedRoot)) {
            throw new InvalidRequestException("path escapes the workspace root");
        }
    }

    private void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(root)) {
            for (Path path : stream.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    private void createSnapshotDirectory(Path relativePath, Path revisionRoot) throws IOException {
        Path target = revisionRoot.resolve(relativePath.toString()).normalize();
        ensureWithinRoot(revisionRoot, target);
        Files.createDirectories(target);
    }

    private boolean shouldSkipDirectory(Path relativePath) {
        for (Path segment : relativePath) {
            String normalizedSegment = segment.toString().toLowerCase(Locale.ROOT);
            if (SOURCE_ONLY_SKIPPED_DIRECTORIES.contains(normalizedSegment)) {
                return true;
            }
        }
        return false;
    }

    private boolean isSpecialNode(BasicFileAttributes attrs) {
        return attrs.isSymbolicLink() || attrs.isOther();
    }

    private boolean isPotentiallySpecialNode(Path path) {
        try {
            BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return isSpecialNode(attrs) || (!attrs.isRegularFile() && !attrs.isDirectory());
        } catch (IOException ex) {
            return false;
        }
    }

    private Path safeRelativePath(Path root, Path candidate) {
        try {
            Path normalizedCandidate = candidate.toAbsolutePath().normalize();
            if (!normalizedCandidate.startsWith(root.toAbsolutePath().normalize())) {
                return null;
            }
            return root.relativize(normalizedCandidate);
        } catch (Exception ex) {
            return null;
        }
    }

    private static final class SnapshotAccumulator {

        private int copiedFileCount;
        private int skippedDirectoryCount;
        private int skippedSpecialNodeCount;
        private final Set<String> skippedTopLevelPaths = new LinkedHashSet<>();

        private void recordCopiedFile() {
            copiedFileCount++;
        }

        private void recordSkippedDirectory(Path relativePath) {
            skippedDirectoryCount++;
            recordTopLevel(relativePath);
        }

        private void recordSkippedSpecialNode(Path relativePath) {
            skippedSpecialNodeCount++;
            recordTopLevel(relativePath);
        }

        private void recordTopLevel(Path relativePath) {
            if (relativePath == null || relativePath.getNameCount() == 0) {
                return;
            }
            skippedTopLevelPaths.add(relativePath.getName(0).toString().replace('\\', '/'));
        }

        private WorkspaceSnapshotResult toResult() {
            return WorkspaceSnapshotResult.builder()
                    .snapshotScope(WorkspaceSnapshotResult.SOURCE_ONLY_SCOPE)
                    .copiedFileCount(copiedFileCount)
                    .skippedDirectoryCount(skippedDirectoryCount)
                    .skippedSpecialNodeCount(skippedSpecialNodeCount)
                    .skippedTopLevelPaths(List.copyOf(skippedTopLevelPaths))
                    .build();
        }
    }
}
