package com.bolt.workbench.backend.modules.chat.domain.message;

/**
 * Conversation 内消息排序策略，避免依赖 createdAt 做稳定排序。
 */
public class ChatMessageSequencePolicy {

    public long next(Long currentMaxSequenceNo) {
        return currentMaxSequenceNo + 1;
    }
}
