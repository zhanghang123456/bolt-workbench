package com.bolt.workbench.backend.common.jsonrpc;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class JsonRpcCodec {

    public static final String VERSION = "2.0";

    private final ObjectMapper objectMapper;

    public JsonRpcInboundMessage decode(String payload) {
        JsonNode root;
        try {
            root = objectMapper.readTree(payload);
        } catch (JsonProcessingException ex) {
            throw new JsonRpcProtocolException(JsonRpcErrorCodes.PARSE_ERROR, "Invalid JSON");
        }
        if (root == null || !root.isObject()) {
            throw new JsonRpcProtocolException(JsonRpcErrorCodes.INVALID_REQUEST, "JSON-RPC payload must be object");
        }
        validateVersion(root);
        if (root.has("method")) {
            return decodeRequestOrNotification(root);
        }
        return decodeResponse(root);
    }

    public String encode(JsonRpcOutboundMessage message) {
        try {
            return objectMapper.writeValueAsString(message);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to encode JSON-RPC message", ex);
        }
    }

    public JsonRpcErrorResponse parseErrorResponse() {
        return new JsonRpcErrorResponse(
                VERSION,
                null,
                new JsonRpcErrorObject(JsonRpcErrorCodes.PARSE_ERROR, "Parse error", null));
    }

    public JsonRpcErrorResponse invalidRequestResponse(JsonRpcId id, String message) {
        return errorResponse(id, JsonRpcErrorCodes.INVALID_REQUEST, message, null);
    }

    public JsonRpcErrorResponse methodNotFoundResponse(JsonRpcId id, String message) {
        return errorResponse(id, JsonRpcErrorCodes.METHOD_NOT_FOUND, message, null);
    }

    public JsonRpcErrorResponse invalidParamsResponse(JsonRpcId id, String message, Object data) {
        return errorResponse(id, JsonRpcErrorCodes.INVALID_PARAMS, message, data);
    }

    public JsonRpcErrorResponse errorResponse(JsonRpcId id, int code, String message, Object data) {
        return new JsonRpcErrorResponse(
                VERSION,
                id,
                new JsonRpcErrorObject(code, message, data));
    }

    private JsonRpcInboundMessage decodeRequestOrNotification(JsonNode root) {
        JsonNode methodNode = root.get("method");
        if (!methodNode.isTextual() || methodNode.asText().isBlank()) {
            throw new JsonRpcProtocolException(JsonRpcErrorCodes.INVALID_REQUEST, "JSON-RPC method must be non-empty string");
        }
        Object params = convertOptional(root.get("params"));
        if (root.has("id")) {
            return new JsonRpcRequest(
                    VERSION,
                    decodeId(root.get("id")),
                    methodNode.asText(),
                    params);
        }
        return new JsonRpcNotification(
                VERSION,
                methodNode.asText(),
                params);
    }

    private JsonRpcInboundMessage decodeResponse(JsonNode root) {
        boolean hasResult = root.has("result");
        boolean hasError = root.has("error");
        if (hasResult == hasError) {
            throw new JsonRpcProtocolException(
                    JsonRpcErrorCodes.INVALID_REQUEST,
                    "JSON-RPC response must contain exactly one of result or error");
        }
        JsonNode idNode = root.get("id");
        JsonRpcId id = idNode == null || idNode.isNull() ? null : decodeId(idNode);
        if (hasResult) {
            return new JsonRpcSuccessResponse(VERSION, id, convertOptional(root.get("result")));
        }
        JsonNode errorNode = root.get("error");
        if (errorNode == null || !errorNode.isObject()) {
            throw new JsonRpcProtocolException(JsonRpcErrorCodes.INVALID_REQUEST, "JSON-RPC error must be object");
        }
        JsonNode codeNode = errorNode.get("code");
        JsonNode messageNode = errorNode.get("message");
        if (!codeNode.isInt() || !messageNode.isTextual() || messageNode.asText().isBlank()) {
            throw new JsonRpcProtocolException(JsonRpcErrorCodes.INVALID_REQUEST, "JSON-RPC error.code/error.message is invalid");
        }
        return new JsonRpcErrorResponse(
                VERSION,
                id,
                new JsonRpcErrorObject(codeNode.asInt(), messageNode.asText(), convertOptional(errorNode.get("data"))));
    }

    private void validateVersion(JsonNode root) {
        JsonNode version = root.get("jsonrpc");
        if (version == null || !version.isTextual() || !VERSION.equals(version.asText())) {
            throw new JsonRpcProtocolException(JsonRpcErrorCodes.INVALID_REQUEST, "JSON-RPC version must be 2.0");
        }
    }

    private JsonRpcId decodeId(JsonNode idNode) {
        if (idNode == null || idNode.isNull()) {
            return null;
        }
        if (idNode.isTextual()) {
            return JsonRpcId.of(idNode.asText());
        }
        if (idNode.isIntegralNumber()) {
            return JsonRpcId.of(idNode.asLong());
        }
        throw new JsonRpcProtocolException(JsonRpcErrorCodes.INVALID_REQUEST, "JSON-RPC id must be string or integer");
    }

    private Object convertOptional(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        return objectMapper.convertValue(node, Object.class);
    }
}
