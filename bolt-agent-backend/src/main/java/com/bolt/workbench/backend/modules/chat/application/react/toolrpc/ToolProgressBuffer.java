package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Component;

@Component
public class ToolProgressBuffer {

    private static final int MAX_TAIL_CHARS = 4000;

    private final ConcurrentMap<String, MutableProgressTail> progressByCommandId = new ConcurrentHashMap<>();

    public void append(ToolRpcMessages.ProgressNotification notification) {
        if (notification == null || notification.params() == null || notification.params().commandId() == null) {
            return;
        }
        MutableProgressTail tail = progressByCommandId.computeIfAbsent(
                notification.params().commandId(),
                ignored -> new MutableProgressTail());
        String stream = notification.params().stream();
        if ("stderr".equalsIgnoreCase(stream)) {
            tail.appendStderr(notification.params().delta());
            return;
        }
        tail.appendStdout(notification.params().delta());
    }

    public ProgressTail drain(String commandId) {
        MutableProgressTail tail = progressByCommandId.remove(commandId);
        if (tail == null) {
            return new ProgressTail(null, null);
        }
        return new ProgressTail(tail.stdout(), tail.stderr());
    }

    public record ProgressTail(String stdoutTail, String stderrTail) {
    }

    private static class MutableProgressTail {

        private final StringBuilder stdout = new StringBuilder();
        private final StringBuilder stderr = new StringBuilder();

        private synchronized void appendStdout(String delta) {
            append(stdout, delta);
        }

        private synchronized void appendStderr(String delta) {
            append(stderr, delta);
        }

        private synchronized String stdout() {
            return stdout.length() == 0 ? null : stdout.toString();
        }

        private synchronized String stderr() {
            return stderr.length() == 0 ? null : stderr.toString();
        }

        private void append(StringBuilder target, String delta) {
            if (delta == null || delta.isEmpty()) {
                return;
            }
            target.append(delta);
            if (target.length() > MAX_TAIL_CHARS) {
                target.delete(0, target.length() - MAX_TAIL_CHARS);
            }
        }
    }
}
