/**
 * Context module for Stage 1.4 chat preparation.
 *
 * <p>This module owns workspace context preparation, summary generation orchestration,
 * file selection, and compatibility rendering for the legacy context contract.</p>
 *
 * <p>This module must not expose HTTP controllers, write SSE frames directly,
 * or depend on LangChain4j executors from llm infrastructure.</p>
 */
package com.bolt.workbench.backend.modules.context;
