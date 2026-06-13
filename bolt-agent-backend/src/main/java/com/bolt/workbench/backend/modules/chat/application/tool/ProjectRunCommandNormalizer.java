package com.bolt.workbench.backend.modules.chat.application.tool;

import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator;
import lombok.experimental.UtilityClass;
import java.util.ArrayList;
import java.util.List;

/**
 * 单一 run command 归一化 helper。
 * 只处理命令起始处的 inline cd，并产出 event 侧可直接使用的 commandForEvent / effectiveCwd。
 */
@UtilityClass
public class ProjectRunCommandNormalizer {

    public static final String DEFAULT_PROJECT_ROOT = "/home/project";
    public static final String LEGACY_PROJECT_ROOT = "/project";
    public static final String CODE_COMMAND_EMPTY_AFTER_NORMALIZATION = "COMMAND_EMPTY_AFTER_NORMALIZATION";
    public static final String CODE_COMMAND_CWD_TRAVERSAL = "COMMAND_CWD_TRAVERSAL";
    public static final String CODE_COMMAND_CWD_ABSOLUTE_FORBIDDEN = "COMMAND_CWD_ABSOLUTE_FORBIDDEN";
    public static final String CODE_COMMAND_CWD_INVALID = "COMMAND_CWD_INVALID";

    /**
     * project_run_command 的统一归一化入口。
     */
    public static RunCommandNormalization normalize(String command) {
        String originalCommand = command;
        String trimmedCommand = command == null ? "" : command.trim();
        if (trimmedCommand.isEmpty()) {
            return RunCommandNormalization.rejected(
                    originalCommand,
                    ProjectActionValidator.CODE_COMMAND_EMPTY,
                    "command must not be blank");
        }

        StartingCd startingCd = parseStartingCd(trimmedCommand);
        if (startingCd == null) {
            return RunCommandNormalization.accepted(
                    originalCommand,
                    trimmedCommand,
                    trimmedCommand,
                    DEFAULT_PROJECT_ROOT);
        }

        if (!startingCd.validSeparator()) {
            return RunCommandNormalization.rejected(
                    originalCommand,
                    CODE_COMMAND_CWD_INVALID,
                    "inline cd must be followed by '&&' or ';'");
        }

        DirectoryNormalization directory = normalizeCdTarget(startingCd.target());
        if (directory.isRejected()) {
            return RunCommandNormalization.rejected(
                    originalCommand,
                    directory.errorCode(),
                    directory.errorMessage());
        }

        String normalizedCommand = startingCd.rest().trim();
        if (normalizedCommand.isEmpty()) {
            return RunCommandNormalization.rejected(
                    originalCommand,
                    CODE_COMMAND_EMPTY_AFTER_NORMALIZATION,
                    "command is empty after inline cd normalization");
        }

        String commandForEvent = directory.relativeCwd().isEmpty()
                ? normalizedCommand
                : "cd " + shellPath(directory.relativeCwd()) + " && " + normalizedCommand;
        return RunCommandNormalization.accepted(
                originalCommand,
                normalizedCommand,
                commandForEvent,
                directory.effectiveCwd());
    }

    private StartingCd parseStartingCd(String command) {
        if (!command.startsWith("cd")) {
            return null;
        }
        if (command.length() > 2 && !Character.isWhitespace(command.charAt(2))) {
            return null;
        }
        int index = 2;
        while (index < command.length() && Character.isWhitespace(command.charAt(index))) {
            index++;
        }
        if (index >= command.length()) {
            return new StartingCd("", "", true);
        }

        String target;
        char first = command.charAt(index);
        if (first == '\'' || first == '"') {
            int close = closingQuote(command, index, first);
            if (close < 0) {
                return new StartingCd("", "", false);
            }
            target = command.substring(index + 1, close);
            index = close + 1;
        } else {
            int targetStart = index;
            while (index < command.length()) {
                char current = command.charAt(index);
                if (Character.isWhitespace(current) || current == ';' || current == '&') {
                    break;
                }
                index++;
            }
            target = command.substring(targetStart, index);
        }

        while (index < command.length() && Character.isWhitespace(command.charAt(index))) {
            index++;
        }
        if (index >= command.length()) {
            return new StartingCd(target, "", true);
        }
        if (command.startsWith("&&", index)) {
            return new StartingCd(target, command.substring(index + 2), true);
        }
        if (command.charAt(index) == ';') {
            return new StartingCd(target, command.substring(index + 1), true);
        }
        return new StartingCd(target, "", false);
    }

    private int closingQuote(String command, int openIndex, char quote) {
        for (int index = openIndex + 1; index < command.length(); index++) {
            char current = command.charAt(index);
            if (current == '\\' && quote == '"' && index + 1 < command.length()) {
                index++;
                continue;
            }
            if (current == quote) {
                return index;
            }
        }
        return -1;
    }

    private DirectoryNormalization normalizeCdTarget(String target) {
        if (target == null || target.isBlank()) {
            return DirectoryNormalization.rejected(
                    CODE_COMMAND_CWD_INVALID,
                    "inline cd target must not be blank");
        }
        if (containsControlCharacter(target)) {
            return DirectoryNormalization.rejected(
                    CODE_COMMAND_CWD_INVALID,
                    "inline cd target contains a control character");
        }
        if (target.startsWith("~") || hasWindowsDrivePrefix(target)) {
            return DirectoryNormalization.rejected(
                    CODE_COMMAND_CWD_INVALID,
                    "inline cd target is outside the project root");
        }

        String normalizedTarget = target.replace('\\', '/');
        String relativeCwd;
        if (normalizedTarget.equals(LEGACY_PROJECT_ROOT) || normalizedTarget.equals(DEFAULT_PROJECT_ROOT)) {
            relativeCwd = "";
        } else if (normalizedTarget.startsWith(LEGACY_PROJECT_ROOT + "/")) {
            relativeCwd = normalizedTarget.substring((LEGACY_PROJECT_ROOT + "/").length());
        } else if (normalizedTarget.startsWith(DEFAULT_PROJECT_ROOT + "/")) {
            relativeCwd = normalizedTarget.substring((DEFAULT_PROJECT_ROOT + "/").length());
        } else if (normalizedTarget.startsWith("/")) {
            return DirectoryNormalization.rejected(
                    CODE_COMMAND_CWD_ABSOLUTE_FORBIDDEN,
                    "inline cd absolute target is outside the project root");
        } else {
            relativeCwd = normalizedTarget;
        }

        DirectoryNormalization directory = normalizeRelativeCwd(relativeCwd);
        if (directory.isRejected()) {
            return directory;
        }

        String effectiveCwd = directory.effectiveCwd();
        if (!DEFAULT_PROJECT_ROOT.equals(effectiveCwd) && !effectiveCwd.startsWith(DEFAULT_PROJECT_ROOT + "/")) {
            return DirectoryNormalization.rejected(
                    CODE_COMMAND_CWD_ABSOLUTE_FORBIDDEN,
                    "inline cd target is outside the project root");
        }
        return directory;
    }

    private DirectoryNormalization normalizeRelativeCwd(String relativeCwd) {
        List<String> segments = new ArrayList<>();
        String normalized = relativeCwd == null ? "" : relativeCwd.replace('\\', '/');
        for (String segment : normalized.split("/")) {
            if (segment.isEmpty() || ".".equals(segment)) {
                continue;
            }
            if ("..".equals(segment)) {
                return DirectoryNormalization.rejected(
                        CODE_COMMAND_CWD_TRAVERSAL,
                        "inline cd target contains '..' traversal segment");
            }
            segments.add(segment);
        }

        String projectRelative = String.join("/", segments);
        String effectiveCwd = projectRelative.isEmpty()
                ? DEFAULT_PROJECT_ROOT
                : DEFAULT_PROJECT_ROOT + "/" + projectRelative;
        return DirectoryNormalization.accepted(projectRelative, effectiveCwd);
    }

    private boolean containsControlCharacter(String value) {
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current < 0x20 || current == 0x7F) {
                return true;
            }
        }
        return false;
    }

    private boolean hasWindowsDrivePrefix(String value) {
        return value.length() >= 2
                && Character.isLetter(value.charAt(0))
                && value.charAt(1) == ':';
    }

    private String shellPath(String path) {
        if (path.matches("[A-Za-z0-9_./+-]+")) {
            return path;
        }
        return "'" + path.replace("'", "'\"'\"'") + "'";
    }

    private record StartingCd(String target, String rest, boolean validSeparator) {
    }

    private record DirectoryNormalization(
            boolean accepted,
            String relativeCwd,
            String effectiveCwd,
            String errorCode,
            String errorMessage) {

        static DirectoryNormalization accepted(String relativeCwd, String effectiveCwd) {
            return new DirectoryNormalization(true, relativeCwd, effectiveCwd, null, null);
        }

        static DirectoryNormalization rejected(String errorCode, String errorMessage) {
            return new DirectoryNormalization(false, null, null, errorCode, errorMessage);
        }

        boolean isRejected() {
            return !accepted;
        }
    }

    /**
     * 归一化结果：原始命令、validator 消费的 normalizedCommand、事件下发 commandForEvent、effectiveCwd。
     */
    public record RunCommandNormalization(
            boolean accepted,
            String originalCommand,
            String normalizedCommand,
            String commandForEvent,
            String effectiveCwd,
            String errorCode,
            String errorMessage) {

        static RunCommandNormalization accepted(
                String originalCommand,
                String normalizedCommand,
                String commandForEvent,
                String effectiveCwd) {
            return new RunCommandNormalization(
                    true, originalCommand, normalizedCommand, commandForEvent, effectiveCwd, null, null);
        }

        static RunCommandNormalization rejected(String originalCommand, String errorCode, String errorMessage) {
            return new RunCommandNormalization(false, originalCommand, null, null, null, errorCode, errorMessage);
        }

        public boolean isRejected() {
            return !accepted;
        }
    }
}
