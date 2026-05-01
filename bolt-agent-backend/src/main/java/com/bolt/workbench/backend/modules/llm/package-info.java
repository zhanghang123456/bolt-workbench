/**
 * LLM utility module for prompt enhancement and lightweight LLM invocation.
 *
 * <p>This module owns /api/llmcall and /api/enhancer compatibility endpoints.
 * It must reuse modules/model for provider, model catalog, credential resolution,
 * and LangChain4j model factory capabilities.</p>
 *
 * <p>This module must not implement /api/chat, RAG, MCP tools, or workspace execution.</p>
 */
package com.bolt.workbench.backend.modules.llm;
