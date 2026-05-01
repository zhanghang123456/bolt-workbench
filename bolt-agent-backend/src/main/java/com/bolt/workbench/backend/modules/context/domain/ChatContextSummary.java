package com.bolt.workbench.backend.modules.context.domain;

import lombok.Value;

/**
 * 表达旧 `chatSummary` annotation 的领域视图，供后续 summary 增量链路直接复用。
 */
@Value
public class ChatContextSummary {

    String summary;
    String chatId;
}
