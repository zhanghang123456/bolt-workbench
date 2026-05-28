package com.bolt.workbench.backend.modules.llm.infrastructure.providerstream;

import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import reactor.core.publisher.Flux;

/**
 * Provider raw stream client 抽象，后续 chat v2 主链路只依赖该边界而不接触具体 provider SDK。
 */
public interface ProviderStreamClient {

    /**
     * 以 PreparedExecution 中冻结的 runtime profile 发起 raw SSE 请求。
     */
    Flux<ProviderStreamChunk> stream(LlmCallApplicationService.PreparedExecution preparedExecution);
}
