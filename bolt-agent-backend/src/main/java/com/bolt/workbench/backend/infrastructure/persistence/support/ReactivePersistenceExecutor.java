package com.bolt.workbench.backend.infrastructure.persistence.support;

import java.util.concurrent.Callable;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * 为阻塞型仓储调用提供统一的 Reactor offload 边界。
 */
@Component
public class ReactivePersistenceExecutor {

    public <T> Mono<T> execute(Callable<T> blockingCall) {
        // 所有阻塞数据库调用统一切到 boundedElastic，避免占用事件循环线程。
        return Mono.fromCallable(blockingCall).subscribeOn(Schedulers.boundedElastic());
    }
}

