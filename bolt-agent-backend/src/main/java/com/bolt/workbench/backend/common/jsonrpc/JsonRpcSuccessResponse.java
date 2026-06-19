package com.bolt.workbench.backend.common.jsonrpc;

public record JsonRpcSuccessResponse(
        String jsonrpc,
        JsonRpcId id,
        Object result) implements JsonRpcInboundMessage, JsonRpcOutboundMessage {
}
