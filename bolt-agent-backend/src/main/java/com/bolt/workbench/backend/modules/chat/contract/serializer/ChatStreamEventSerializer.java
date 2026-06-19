package com.bolt.workbench.backend.modules.chat.contract.serializer;

import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;

/**
 * 定义 Chat 流事件到输出文本的序列化接口。
 */
public interface ChatStreamEventSerializer {

    /**
     * 将单个流事件序列化为输出片段。
     */
    String serialize(StreamEventDto event);
}
