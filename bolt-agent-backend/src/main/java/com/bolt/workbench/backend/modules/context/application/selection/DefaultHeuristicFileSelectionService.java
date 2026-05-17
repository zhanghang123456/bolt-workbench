package com.bolt.workbench.backend.modules.context.application.selection;

import com.bolt.workbench.backend.modules.context.domain.CodeContextBuffer;
import com.bolt.workbench.backend.modules.context.domain.ContextMessage;
import com.bolt.workbench.backend.modules.context.domain.ContextMessageRole;
import com.bolt.workbench.backend.modules.context.domain.LockedFilePolicy;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFile;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileIndex;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * 默认启发式选择器：优先保留 locked/current 文件，再按最后用户消息匹配路径。
 */
@Service
public class DefaultHeuristicFileSelectionService implements HeuristicFileSelectionService {

    private static final int DEFAULT_MAX_CONTEXT_FILES = 5;
    private final LockedFilePolicy lockedFilePolicy = new LockedFilePolicy();

    /**
     * 选择最多 maxContextFiles 个 available 文件，available 视图已排除 ignored path。
     */
    @Override
    public List<String> select(HeuristicFileSelectionCommand command) {
        WorkspaceFileIndex index = command == null ? null : command.getWorkspaceFileIndex();
        if (index == null || index.getAvailableRelativePaths().isEmpty()) {
            return List.of();
        }
        int maxFiles = resolveMaxFiles(command.getMaxContextFiles());
        LinkedHashSet<String> selected = new LinkedHashSet<>();
        addLockedFiles(index, selected, maxFiles);
        addCurrentFiles(index, command.getCurrentCodeContextBuffer(), selected, maxFiles);
        addMessageMatchedFiles(index, lastUserText(command.getSanitizedMessages()), selected, maxFiles);
        addFirstAvailableFiles(index, selected, maxFiles);
        return List.copyOf(selected);
    }

    private void addLockedFiles(WorkspaceFileIndex index, Set<String> selected, int maxFiles) {
        for (String relativePath : index.getAvailableRelativePaths()) {
            if (selected.size() >= maxFiles) {
                return;
            }
            WorkspaceFile file = index.findAvailableByRelativePath(relativePath).orElse(null);
            if (file != null && lockedFilePolicy.isLocked(file)) {
                selected.add(relativePath);
            }
        }
    }

    private void addCurrentFiles(WorkspaceFileIndex index, CodeContextBuffer currentBuffer, Set<String> selected, int maxFiles) {
        if (currentBuffer == null || currentBuffer.getFiles() == null) {
            return;
        }
        for (String relativePath : currentBuffer.getFiles()) {
            if (selected.size() >= maxFiles) {
                return;
            }
            if (index.findAvailableByRelativePath(relativePath).isPresent()) {
                selected.add(relativePath);
            }
        }
    }

    private void addMessageMatchedFiles(WorkspaceFileIndex index, String lastUserText, Set<String> selected, int maxFiles) {
        if (lastUserText == null || lastUserText.isBlank()) {
            return;
        }
        String normalizedText = lastUserText.toLowerCase(Locale.ROOT);
        for (String relativePath : index.getAvailableRelativePaths()) {
            if (selected.size() >= maxFiles) {
                return;
            }
            String fileName = fileName(relativePath).toLowerCase(Locale.ROOT);
            if (normalizedText.contains(fileName) || normalizedText.contains(relativePath.toLowerCase(Locale.ROOT))) {
                selected.add(relativePath);
            }
        }
    }

    private void addFirstAvailableFiles(WorkspaceFileIndex index, Set<String> selected, int maxFiles) {
        for (String relativePath : index.getAvailableRelativePaths()) {
            if (selected.size() >= maxFiles) {
                return;
            }
            selected.add(relativePath);
        }
    }

    private String lastUserText(List<ContextMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return "";
        }
        for (int index = messages.size() - 1; index >= 0; index--) {
            ContextMessage message = messages.get(index);
            if (message != null && message.getRole() == ContextMessageRole.USER) {
                return String.valueOf(message.getContent());
            }
        }
        return "";
    }

    private int resolveMaxFiles(Integer maxContextFiles) {
        return maxContextFiles == null || maxContextFiles <= 0 ? DEFAULT_MAX_CONTEXT_FILES : maxContextFiles;
    }

    private String fileName(String relativePath) {
        int separatorIndex = relativePath == null ? -1 : relativePath.lastIndexOf('/');
        return separatorIndex < 0 ? relativePath : relativePath.substring(separatorIndex + 1);
    }
}
