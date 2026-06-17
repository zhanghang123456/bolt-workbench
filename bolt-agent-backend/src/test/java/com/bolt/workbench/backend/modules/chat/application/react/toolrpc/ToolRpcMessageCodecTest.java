package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class ToolRpcMessageCodecTest {

    private final ToolRpcMessageCodec codec = new ToolRpcMessageCodec(new ObjectMapper());

    @Test
    void shouldDecodeExecuteRequestFixture() {
        ToolRpcMessages.ExecuteRequest request = codec.decodeRequest("""
                {
                  "jsonrpc": "2.0",
                  "id": "run_001:step_2:call_write_001:attempt_1",
                  "method": "tool/execute",
                  "params": {
                    "commandId": "run_001:step_2:call_write_001:attempt_1",
                    "runId": "run_001",
                    "stepIndex": 2,
                    "toolCallId": "call_write_001",
                    "toolName": "project_write_file",
                    "arguments": {
                      "filePath": "src/App.tsx",
                      "content": "export default function App() { return <div>Hello</div>; }"
                    },
                    "deadlineMs": 30000
                  }
                }
                """);

        assertEquals("run_001:step_2:call_write_001:attempt_1", request.id());
        assertEquals("project_write_file", request.params().toolName());
        assertEquals("src/App.tsx", request.params().arguments().get("filePath"));
    }

    @Test
    void shouldDecodeResultAndErrorFixtures() {
        ToolRpcMessages.InboundMessage result = codec.decodeInbound("""
                {
                  "jsonrpc": "2.0",
                  "id": "run_001:step_3:call_cmd_001:attempt_1",
                  "result": {
                    "commandId": "run_001:step_3:call_cmd_001:attempt_1",
                    "runId": "run_001",
                    "stepIndex": 3,
                    "toolCallId": "call_cmd_001",
                    "toolName": "project_run_command",
                    "status": "success",
                    "summary": "Command exited with code 0",
                    "data": {
                      "command": "npm run build",
                      "stdoutTail": "build complete",
                      "stderrTail": "",
                      "exitCode": 0,
                      "durationMs": 1532
                    }
                  }
                }
                """);
        ToolRpcMessages.InboundMessage error = codec.decodeInbound("""
                {
                  "jsonrpc": "2.0",
                  "id": "run_001:step_3:call_cmd_002:attempt_1",
                  "error": {
                    "code": -32010,
                    "message": "Command exited with non-zero code",
                    "data": {
                      "commandId": "run_001:step_3:call_cmd_002:attempt_1",
                      "runId": "run_001",
                      "stepIndex": 3,
                      "toolCallId": "call_cmd_002",
                      "toolName": "project_run_command",
                      "errorCode": "COMMAND_EXIT_NONZERO",
                      "stdoutTail": "vite building...",
                      "stderrTail": "Build failed",
                      "exitCode": 1
                    }
                  }
                }
                """);

        assertInstanceOf(ToolRpcMessages.ResultEnvelope.class, result);
        assertInstanceOf(ToolRpcMessages.ErrorEnvelope.class, error);
    }

    @Test
    void shouldRejectInvalidJsonrpcVersion() {
        assertThrows(InvalidRequestException.class, () -> codec.decodeInbound("""
                {
                  "jsonrpc": "1.0",
                  "method": "tool/progress",
                  "params": {}
                }
                """));
    }

    @Test
    void shouldRejectUnknownMethod() {
        assertThrows(InvalidRequestException.class, () -> codec.decodeInbound("""
                {
                  "jsonrpc": "2.0",
                  "method": "tool/unknown",
                  "params": {}
                }
                """));
    }
}
