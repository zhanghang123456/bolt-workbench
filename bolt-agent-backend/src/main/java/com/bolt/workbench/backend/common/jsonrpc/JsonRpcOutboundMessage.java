package com.bolt.workbench.backend.common.jsonrpc;

public sealed interface JsonRpcOutboundMessage extends JsonRpcMessage
        permits JsonRpcRequest, JsonRpcNotification, JsonRpcSuccessResponse, JsonRpcErrorResponse {
}
