package com.bolt.workbench.backend.modules.chat.application.react.loop;

import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import reactor.core.publisher.Flux;

public interface ReActLoopRunner {

    Flux<ChatStreamEvent> run(ReActExecutionContext context);
}
