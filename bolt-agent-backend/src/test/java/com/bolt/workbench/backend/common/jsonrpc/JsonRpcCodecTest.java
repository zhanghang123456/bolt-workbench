package com.bolt.workbench.backend.common.jsonrpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JsonRpcCodecTest {

    private final JsonRpcCodec codec = new JsonRpcCodec(new ObjectMapper());

    @Test
    void shouldDecodeValidRequest() {
        JsonRpcInboundMessage message = codec.decode("""
                {"jsonrpc":"2.0","id":"req-1","method":"tool/execute","params":{"k":"v"}}
                """);
        JsonRpcRequest request = assertInstanceOf(JsonRpcRequest.class, message);
        assertEquals("req-1", request.id().asString());
        assertEquals("tool/execute", request.method());
    }

    @Test
    void shouldDecodeValidNotification() {
        JsonRpcInboundMessage message = codec.decode("""
                {"jsonrpc":"2.0","method":"executor/heartbeat","params":{"sequence":1}}
                """);
        JsonRpcNotification notification = assertInstanceOf(JsonRpcNotification.class, message);
        assertEquals("executor/heartbeat", notification.method());
    }

    @Test
    void shouldDecodeValidSuccessResponse() {
        JsonRpcInboundMessage message = codec.decode("""
                {"jsonrpc":"2.0","id":"req-1","result":{"status":"ok"}}
                """);
        JsonRpcSuccessResponse response = assertInstanceOf(JsonRpcSuccessResponse.class, message);
        assertEquals("req-1", response.id().asString());
    }

    @Test
    void shouldDecodeValidErrorResponse() {
        JsonRpcInboundMessage message = codec.decode("""
                {"jsonrpc":"2.0","id":"req-1","error":{"code":-32602,"message":"bad params","data":{"field":"x"}}}
                """);
        JsonRpcErrorResponse response = assertInstanceOf(JsonRpcErrorResponse.class, message);
        assertEquals(-32602, response.error().code());
    }

    @Test
    void shouldRejectInvalidJson() {
        JsonRpcProtocolException ex = assertThrows(JsonRpcProtocolException.class, () -> codec.decode("{"));
        assertEquals(JsonRpcErrorCodes.PARSE_ERROR, ex.getCode());
    }

    @Test
    void shouldRejectMissingJsonRpc() {
        JsonRpcProtocolException ex = assertThrows(JsonRpcProtocolException.class, () -> codec.decode("""
                {"id":"req-1","method":"x"}
                """));
        assertEquals(JsonRpcErrorCodes.INVALID_REQUEST, ex.getCode());
    }

    @Test
    void shouldRejectWrongJsonRpcVersion() {
        JsonRpcProtocolException ex = assertThrows(JsonRpcProtocolException.class, () -> codec.decode("""
                {"jsonrpc":"1.0","id":"req-1","method":"x"}
                """));
        assertEquals(JsonRpcErrorCodes.INVALID_REQUEST, ex.getCode());
    }

    @Test
    void shouldRejectMethodNonString() {
        JsonRpcProtocolException ex = assertThrows(JsonRpcProtocolException.class, () -> codec.decode("""
                {"jsonrpc":"2.0","id":"req-1","method":1}
                """));
        assertEquals(JsonRpcErrorCodes.INVALID_REQUEST, ex.getCode());
    }

    @Test
    void shouldRejectInvalidIdType() {
        JsonRpcProtocolException ex = assertThrows(JsonRpcProtocolException.class, () -> codec.decode("""
                {"jsonrpc":"2.0","id":{},"method":"x"}
                """));
        assertEquals(JsonRpcErrorCodes.INVALID_REQUEST, ex.getCode());
    }

    @Test
    void shouldRejectResponseWithBothResultAndError() {
        JsonRpcProtocolException ex = assertThrows(JsonRpcProtocolException.class, () -> codec.decode("""
                {"jsonrpc":"2.0","id":"req-1","result":{},"error":{"code":-1,"message":"bad"}}
                """));
        assertEquals(JsonRpcErrorCodes.INVALID_REQUEST, ex.getCode());
    }

    @Test
    void shouldRejectResponseWithoutResultAndError() {
        JsonRpcProtocolException ex = assertThrows(JsonRpcProtocolException.class, () -> codec.decode("""
                {"jsonrpc":"2.0","id":"req-1"}
                """));
        assertEquals(JsonRpcErrorCodes.INVALID_REQUEST, ex.getCode());
    }

    @Test
    void shouldEncodeStandardErrors() {
        String parse = codec.encode(codec.parseErrorResponse());
        String invalid = codec.encode(codec.invalidRequestResponse(JsonRpcId.of("req-1"), "bad request"));
        String methodNotFound = codec.encode(codec.methodNotFoundResponse(JsonRpcId.of("req-2"), "unknown method"));
        String invalidParams = codec.encode(codec.invalidParamsResponse(JsonRpcId.of("req-3"), "bad params", Map.of("field", "x")));

        assertEquals(true, parse.contains("\"code\":-32700"));
        assertEquals(true, invalid.contains("\"code\":-32600"));
        assertEquals(true, methodNotFound.contains("\"code\":-32601"));
        assertEquals(true, invalidParams.contains("\"code\":-32602"));
    }
}
