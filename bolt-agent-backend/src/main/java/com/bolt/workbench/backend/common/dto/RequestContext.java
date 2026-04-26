package com.bolt.workbench.backend.common.dto;

import lombok.Value;

import java.util.Map;

@Value
public class RequestContext {

    String traceId;
    String requestId;
    String clientVersion;
    String workspaceId;
    String conversationId;
    Map<String, String> headers;
    Map<String, String> cookies;
}
