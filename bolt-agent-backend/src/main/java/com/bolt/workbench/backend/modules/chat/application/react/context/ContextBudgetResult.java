package com.bolt.workbench.backend.modules.chat.application.react.context;

import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;

public record ContextBudgetResult(LlmPrompt prompt, ContextBudgetDecision decision) {}
