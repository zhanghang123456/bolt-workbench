package com.bolt.workbench.backend.common.exception;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ApiErrorDto {

    private String code;
    private String message;
    private String traceId;
    private Map<String, Object> details;
}
