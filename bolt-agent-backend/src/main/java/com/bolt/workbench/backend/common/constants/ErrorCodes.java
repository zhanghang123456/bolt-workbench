package com.bolt.workbench.backend.common.constants;

import lombok.experimental.UtilityClass;

@UtilityClass
public class ErrorCodes {
    public static final String INVALID_REQUEST = "INVALID_REQUEST";
    public static final String INVALID_PROVIDER = "INVALID_PROVIDER";
    public static final String INVALID_MODEL = "INVALID_MODEL";
    public static final String CREDENTIAL_NOT_FOUND = "CREDENTIAL_NOT_FOUND";
    public static final String CREDENTIAL_INVALID = "CREDENTIAL_INVALID";
    public static final String ROUTE_NOT_ENABLED = "ROUTE_NOT_ENABLED";
    public static final String STREAM_SERIALIZATION_ERROR = "STREAM_SERIALIZATION_ERROR";
    public static final String STREAM_WRITE_ERROR = "STREAM_WRITE_ERROR";
    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";
}
