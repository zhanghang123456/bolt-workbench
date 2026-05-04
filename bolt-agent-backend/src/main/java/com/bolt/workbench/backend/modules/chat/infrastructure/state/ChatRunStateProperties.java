package com.bolt.workbench.backend.modules.chat.infrastructure.state;

import java.time.Duration;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * ChatRun 运行态配置：控制 lock/cancel 的存储模式与轮询节奏。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "bolt.chat.run-state")
public class ChatRunStateProperties {

    private Mode mode = Mode.MEMORY;
    private Duration cancellationPollInterval = Duration.ofMillis(300);

    public enum Mode {
        MEMORY,
        REDIS
    }
}
