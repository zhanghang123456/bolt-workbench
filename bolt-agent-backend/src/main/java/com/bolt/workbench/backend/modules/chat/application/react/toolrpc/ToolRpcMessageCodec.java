package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ToolRpcMessageCodec {

    private final ObjectMapper objectMapper;

    public String encodeRequest(ToolRpcMessages.ExecuteRequest request) {
        try {
            return objectMapper.writeValueAsString(request);
        } catch (JsonProcessingException ex) {
            throw new InvalidRequestException("Failed to encode Tool RPC request");
        }
    }

    public ToolRpcMessages.ExecuteRequest decodeRequest(String payload) {
        JsonNode root = readRoot(payload);
        validateVersion(root);
        String method = text(root, "method");
        if (!ToolRpcMessages.METHOD_TOOL_EXECUTE.equals(method)) {
            throw new InvalidRequestException("Unknown Tool RPC method: " + method);
        }
        return treeToValue(root, ToolRpcMessages.ExecuteRequest.class);
    }

    public ToolRpcMessages.InboundMessage decodeInbound(String payload) {
        JsonNode root = readRoot(payload);
        validateVersion(root);
        if (root.hasNonNull("method")) {
            String method = text(root, "method");
            if (!ToolRpcMessages.METHOD_TOOL_PROGRESS.equals(method)) {
                throw new InvalidRequestException("Unknown Tool RPC method: " + method);
            }
            return treeToValue(root, ToolRpcMessages.ProgressNotification.class);
        }
        if (root.has("result")) {
            return treeToValue(root, ToolRpcMessages.ResultEnvelope.class);
        }
        if (root.has("error")) {
            return treeToValue(root, ToolRpcMessages.ErrorEnvelope.class);
        }
        throw new InvalidRequestException("Unsupported Tool RPC payload");
    }

    private JsonNode readRoot(String payload) {
        try {
            return objectMapper.readTree(payload);
        } catch (JsonProcessingException ex) {
            throw new InvalidRequestException("Tool RPC payload is not valid JSON");
        }
    }

    private void validateVersion(JsonNode root) {
        String version = text(root, "jsonrpc");
        if (!ToolRpcMessages.JSONRPC_VERSION.equals(version)) {
            throw new InvalidRequestException("Tool RPC jsonrpc must equal 2.0");
        }
    }

    private String text(JsonNode root, String fieldName) {
        JsonNode value = root == null ? null : root.get(fieldName);
        return value == null || value.isNull() ? null : value.asText();
    }

    private <T> T treeToValue(JsonNode root, Class<T> type) {
        try {
            return objectMapper.treeToValue(root, type);
        } catch (JsonProcessingException ex) {
            throw new InvalidRequestException("Tool RPC payload does not match expected schema");
        }
    }
}
