package com.bolt.workbench.backend.modules.llm.domain;

/**
 * Prompt 渲染器类型。MUSTACHE 仅预留，默认实现仍为简单占位符或原文。
 */
public enum PromptRendererType {
    SIMPLE_PLACEHOLDER,
    RAW,
    MUSTACHE
}
