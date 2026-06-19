package com.bolt.workbench.backend.common.jsonrpc;

public record JsonRpcErrorObject(
        int code,
        String message,
        Object data) {
}
