package com.bolt.workbench.backend.contract.dto.stream;

import lombok.Getter;

import java.time.Instant;

@Getter
public class TokenEventDto extends StreamEventDto {

    private final String token;

    public TokenEventDto(String traceId, Instant timestamp, String token) {
        super("token", traceId, timestamp);
        this.token = token;
    }
}
