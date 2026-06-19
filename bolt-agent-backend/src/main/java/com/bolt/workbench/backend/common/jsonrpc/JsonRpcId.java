package com.bolt.workbench.backend.common.jsonrpc;

import com.fasterxml.jackson.annotation.JsonValue;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;

@Getter
@EqualsAndHashCode
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public final class JsonRpcId {

    private final Object value;

    public static JsonRpcId of(String value) {
        return new JsonRpcId(value);
    }

    public static JsonRpcId of(long value) {
        return new JsonRpcId(value);
    }

    public static JsonRpcId from(Object value) {
        if (value instanceof String text) {
            return of(text);
        }
        if (value instanceof Integer integer) {
            return of(integer.longValue());
        }
        if (value instanceof Long longValue) {
            return of(longValue);
        }
        throw new JsonRpcProtocolException(JsonRpcErrorCodes.INVALID_REQUEST, "JSON-RPC id must be string or integer");
    }

    public boolean isString() {
        return value instanceof String;
    }

    public String asString() {
        return value == null ? null : String.valueOf(value);
    }

    @JsonValue
    public Object jsonValue() {
        return value;
    }
}
