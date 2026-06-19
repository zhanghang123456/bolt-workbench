package com.bolt.workbench.backend.common.jsonrpc;

public record JsonRpcRequest(
        String jsonrpc,
        JsonRpcId id,
        String method,
        Object params) implements JsonRpcInboundMessage, JsonRpcOutboundMessage {
}
