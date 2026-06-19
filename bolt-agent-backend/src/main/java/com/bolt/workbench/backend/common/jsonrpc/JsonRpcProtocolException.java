package com.bolt.workbench.backend.common.jsonrpc;

import lombok.Getter;

@Getter
public class JsonRpcProtocolException extends RuntimeException {

    private final int code;

    public JsonRpcProtocolException(int code, String message) {
        super(message);
        this.code = code;
    }
}
