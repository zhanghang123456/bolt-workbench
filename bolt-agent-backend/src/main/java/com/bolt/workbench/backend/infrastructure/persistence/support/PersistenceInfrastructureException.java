package com.bolt.workbench.backend.infrastructure.persistence.support;

/**
 * 仓储层统一异常，避免把数据库驱动细节直接泄漏到上层。
 */
public class PersistenceInfrastructureException extends RuntimeException {

    public PersistenceInfrastructureException(String message, Throwable cause) {
        super(message, cause);
    }
}

