package com.bolt.workbench.backend.modules.model.infrastructure.credential;

public enum CredentialSource {
    REQUEST_BODY,
    REQUEST_HEADER,
    LEGACY_COOKIE,
    SERVER_ENV,
    PROVIDER_DEFAULT
}
