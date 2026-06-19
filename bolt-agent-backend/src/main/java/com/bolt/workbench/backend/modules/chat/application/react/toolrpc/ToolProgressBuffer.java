package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ToolProgressParams;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Component;

@Component
public class ToolProgressBuffer {

    private static final int MAX_TAIL_CHARS = 4000;

    private final ConcurrentMap<String, MutableProgressTail> progressByCommandId = new ConcurrentHashMap<>();

    public void append(ToolProgressParams params) {
        if (params == null || params.getCommandId() == null) {
            return;
        }
        MutableProgressTail tail = progressByCommandId.computeIfAbsent(
                params.getCommandId(),
                ignored -> new MutableProgressTail());
        String stream = params.getStream();
        if ("stderr".equalsIgnoreCase(stream)) {
            tail.appendStderr(params.getDelta());
            return;
        }
        tail.appendStdout(params.getDelta());
    }

    public ProgressTail drain(String commandId) {
        MutableProgressTail tail = progressByCommandId.remove(commandId);
        if (tail == null) {
            return new ProgressTail(null, null);
        }
        return new ProgressTail(tail.stdout(), tail.stderr());
    }

    public ProgressTail snapshot(String commandId) {
        MutableProgressTail tail = progressByCommandId.get(commandId);
        if (tail == null) {
            return new ProgressTail(null, null);
        }
        return new ProgressTail(tail.stdout(), tail.stderr());
    }

    public void clear(String commandId) {
        if (commandId == null) {
            return;
        }
        progressByCommandId.remove(commandId);
    }

    public void clearAll(Iterable<String> commandIds) {
        if (commandIds == null) {
            return;
        }
        for (String commandId : commandIds) {
            clear(commandId);
        }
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
