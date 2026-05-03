package com.bolt.workbench.backend.modules.chat.contract.serializer;

import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;

/**
 * 预留 Chat 模块事件序列化边界，后续再桥接 legacy wire format。
 */
public interface ChatStreamEventSerializer {

    /**
     * 将单个流事件转换为输出片段，当前阶段只冻结接口不落具体协议实现。
     */
    String serialize(StreamEventDto event);
}
