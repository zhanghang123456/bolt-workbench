package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import java.util.Map;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class ToolArgumentValidationResult {

    private boolean accepted;
    @Builder.Default
    private Map<String, Object> arguments = Map.of();
    private String errorCode;
    private String errorMessage;

    public static ToolArgumentValidationResult accepted(Map<String, Object> arguments) {
        return ToolArgumentValidationResult.builder()
                .accepted(true)
                .arguments(arguments == null ? Map.of() : Map.copyOf(arguments))
                .build();
    }

    public static ToolArgumentValidationResult rejected(String errorCode, String errorMessage) {
        return ToolArgumentValidationResult.builder()
                .accepted(false)
                .errorCode(errorCode)
                .errorMessage(errorMessage)
                .build();
    }
}
