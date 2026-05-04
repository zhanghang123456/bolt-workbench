package com.bolt.workbench.backend.infrastructure.persistence.id;

/**
 * 统一收口持久化主键生成策略，避免各模块散落不同实现。
 */
public interface IdGenerator {

    Long nextId();
}

