package com.bolt.workbench.backend.modules.chat.application.react.context;

import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;

public interface ContextTokenEstimator {

    long estimate(LlmPrompt prompt);
}
