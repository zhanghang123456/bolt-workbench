package com.bolt.workbench.backend.modules.context.application.query;

import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversationId;
import com.bolt.workbench.backend.modules.chat.domain.runid.ChatRunId;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotId;
import java.util.List;
import java.util.Optional;

/**
 * 快照回放查询服务，统一对外暴露按 run/snapshot/conversation 的读取能力。
 */
public interface ContextSnapshotQueryService {

    /**
     * 按 runId 查询主快照，优先走 snapshot.run_id，必要时回退 chat_run.context_snapshot_id。
     */
    Optional<ContextSnapshotView> findByRunId(ChatRunId runId);

    /**
     * 按 snapshotId 查询快照详情，用于内部回放诊断。
     */
    Optional<ContextSnapshotView> findBySnapshotId(ContextSnapshotId snapshotId);

    /**
     * 查询指定 snapshot 的文件选择结果，不返回文件正文。
     */
    List<ContextSelectedFileView> findSelectedFiles(ContextSnapshotId snapshotId);

    /**
     * 按会话倒序查询最近 N 条快照，N 会在服务层进行上限保护。
     */
    List<ContextSnapshotView> findLatestByConversationId(ChatConversationId conversationId, int limit);
}

