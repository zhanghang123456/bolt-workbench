package com.bolt.workbench.backend.common.jsonrpc;

public record JsonRpcNotification(
        String jsonrpc,
        String method,
        Object params) implements JsonRpcInboundMessage, JsonRpcOutboundMessage {
}
