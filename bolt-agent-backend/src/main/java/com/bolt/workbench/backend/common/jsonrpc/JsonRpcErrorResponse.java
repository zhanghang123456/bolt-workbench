package com.bolt.workbench.backend.common.jsonrpc;

public record JsonRpcErrorResponse(
        String jsonrpc,
        JsonRpcId id,
        JsonRpcErrorObject error) implements JsonRpcInboundMessage, JsonRpcOutboundMessage {
}
