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
    public static final String PROMPT_TEMPLATE_NOT_FOUND = "PROMPT_TEMPLATE_NOT_FOUND";
    public static final String PROMPT_VERSION_NOT_FOUND = "PROMPT_VERSION_NOT_FOUND";
    public static final String PROMPT_BINDING_NOT_FOUND = "PROMPT_BINDING_NOT_FOUND";
    public static final String PROMPT_RENDER_VARIABLE_MISSING = "PROMPT_RENDER_VARIABLE_MISSING";
    public static final String PROMPT_RENDER_FAILED = "PROMPT_RENDER_FAILED";
    public static final String PROMPT_SNAPSHOT_FAILED = "PROMPT_SNAPSHOT_FAILED";
    public static final String PROMPT_PUBLICATION_CONFLICT = "PROMPT_PUBLICATION_CONFLICT";
    public static final String PROMPT_ADMIN_DISABLED = "PROMPT_ADMIN_DISABLED";
    public static final String UNSUPPORTED_MEDIA_TYPE = "UNSUPPORTED_MEDIA_TYPE";
    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";
}
