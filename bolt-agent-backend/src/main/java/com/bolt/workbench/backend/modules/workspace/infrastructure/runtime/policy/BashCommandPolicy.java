package com.bolt.workbench.backend.modules.workspace.infrastructure.runtime.policy;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.modules.workspace.application.runtime.WorkspaceCommandRequest;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 对 workspace bash 命令做前置策略校验，限制长驻、越界和高风险命令。
 */
@Component
public class BashCommandPolicy {

    private static final int MAX_COMMAND_LENGTH = 4096;

    private static final List<Pattern> DENIED_PATTERNS = List.of(
            Pattern.compile("(?i)\\b(npm|pnpm|yarn|bun)\\s+(run\\s+)?dev\\b"),
            Pattern.compile("(?i)\\b(next|vite|webpack|parcel)\\s+(dev|serve)\\b"),
            Pattern.compile("(?i)\\b(tail\\s+-f|watch\\s+|nodemon\\b|nohup\\b|tmux\\b|screen\\b)"),
            Pattern.compile("(?i)(^|\\s)while\\s+true\\b"),
            Pattern.compile("(?i)(^|\\s)cd\\s+\\.\\.(\\s|$)"),
            Pattern.compile("(?i)(^|\\s)cd\\s+/(\\s|$)"),
            Pattern.compile("(?i)(^|\\s)(rm|sudo|shutdown|reboot|halt|poweroff)\\b"),
            Pattern.compile("(?i)(^|\\s)(curl|wget)\\b[^|]*\\|\\s*(sh|bash|zsh|pwsh|powershell)\\b"),
            Pattern.compile("(?i)(^|\\s)(nc|ncat|netcat)\\b"),
            Pattern.compile("(?i)(^|\\s)(docker|podman)\\b")
    );

    public CommandPolicyDecision validate(WorkspaceCommandRequest request) {
        String command = request == null ? null : request.getCommand();
        if (command == null || command.isBlank()) {
            throw new InvalidRequestException("workspace command must not be blank");
        }
        if (command.length() > MAX_COMMAND_LENGTH) {
            throw new InvalidRequestException("workspace command is too long");
        }
        for (Pattern pattern : DENIED_PATTERNS) {
            if (pattern.matcher(command).find()) {
                throw new InvalidRequestException("workspace command is rejected by policy");
            }
        }
        return new CommandPolicyDecision(
                command.trim(),
                isNetworkAllowed(request == null ? null : request.getNetworkPolicy()));
    }

    private boolean isNetworkAllowed(String networkPolicy) {
        if (networkPolicy == null || networkPolicy.isBlank()) {
            return false;
        }
        String normalized = networkPolicy.trim().toLowerCase(Locale.ROOT);
        return "allow".equals(normalized) || "enabled".equals(normalized) || "on".equals(normalized);
    }

    public record CommandPolicyDecision(String normalizedCommand, boolean networkAllowed) {
    }
}
