package com.bolt.workbench.backend.common.jsonrpc;

public sealed interface JsonRpcInboundMessage extends JsonRpcMessage
        permits JsonRpcRequest, JsonRpcNotification, JsonRpcSuccessResponse, JsonRpcErrorResponse {
}
