package com.bolt.workbench.backend.modules.chat.application.projectaction;

import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectAction;
import com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.LegacyBoltArtifactParser;
import com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.ParsedBoltAction;
import com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.ParsedBoltArtifact;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;

/**
 * Chat 主链路 per-stream ProjectAction v1 事件发射器。
 * 单个 HTTP 请求作用域内：
 * 　- 维护 sequence 单调递增；
 * 　- 维护 artifact / action 维度的去重集合，避免后续 segment 重发；
 * 　- parser / normalizer 抛错时合并为空结果 + warn 日志，绝不向上抛出导致 token 流中断。
 * <p>
 * 实例必须通过 {@link ChatProjectActionStreamEmitterFactory} 创建，工厂集中处理 feature flag / chatMode 闸门。
 */
@Slf4j
public final class ChatProjectActionStreamEmitter {

    /** sequence 与契约保持一致：单 run 内单调递增，包含 error 事件。 */
    private int sequence = 0;

    /** 已发过 artifact.open 的 artifactId 集合，按出现顺序保留以便兜底 close。 */
    private final LinkedHashSet<String> openedArtifacts = new LinkedHashSet<>();

    /** 已发过 artifact.close 的 artifactId 集合。 */
    private final Set<String> closedArtifacts = new HashSet<>();

    /** 已发过任意 action 事件的 key 集合，格式 "artifactId::actionRef"。 */
    private final Set<String> emittedActions = new HashSet<>();

    private final boolean enabled;
    private final String traceId;
    private final String runId;
    private final LegacyBoltArtifactParser parser;
    private final ProjectActionNormalizer normalizer;
    private final ProjectActionStreamEventMapper mapper;

    ChatProjectActionStreamEmitter(
            boolean enabled,
            String traceId,
            String runId,
            LegacyBoltArtifactParser parser,
            ProjectActionNormalizer normalizer,
            ProjectActionStreamEventMapper mapper) {
        this.enabled = enabled;
        this.traceId = traceId;
        this.runId = runId;
        this.parser = parser;
        this.normalizer = normalizer;
        this.mapper = mapper;
    }

    /**
     * 构造一个永远 no-op 的发射器，用于测试 / 默认注入 / 未灰度环境。
     */
    public static ChatProjectActionStreamEmitter disabled() {
        return new ChatProjectActionStreamEmitter(false, null, null, null, null, null);
    }

    /**
     * 在 segment 末尾调用：基于截止当前 segment 的 assistant 文本，发射本轮新增的 ProjectAction v1 事件。
     * 同一 artifact / action 只会发射一次；parser 未闭合的 artifact 不会提前 close。
     * parser / normalizer 抛错时返回空列表，不会破坏 token 流。
     */
    public List<StreamEventDto> emit(String assistantText) {
        if (!enabled || assistantText == null || assistantText.isEmpty()) {
            return Collections.emptyList();
        }
        List<ParsedBoltArtifact> artifacts;
        try {
            artifacts = parser.parse(assistantText);
            if (artifacts.isEmpty() && containsStandaloneBoltAction(assistantText)) {
                log.warn("Standalone boltAction detected without boltArtifact, wrapping synthetically, runId={}, traceId={}",
                        runId, traceId);
                artifacts = parser.parse("<boltArtifact id=\"synthetic-recovered-actions\" title=\"Recovered Project Actions\">"
                        + assistantText
                        + "</boltArtifact>");
            }
        } catch (RuntimeException ex) {
            log.warn("ProjectAction parser failed, runId={}, traceId={}", runId, traceId, ex);
            return Collections.emptyList();
        }
        if (artifacts.isEmpty()) {
            return Collections.emptyList();
        }
        NormalizationResult normalization;
        try {
            normalization = normalizer.normalize(artifacts);
        } catch (RuntimeException ex) {
            log.warn("ProjectAction normalizer failed, runId={}, traceId={}", runId, traceId, ex);
            return Collections.emptyList();
        }
        Map<String, ProjectAction> acceptedIndex = indexAccepted(normalization.getAccepted());
        Map<String, RejectedProjectAction> rejectedIndex = indexRejected(normalization.getRejected());

        List<StreamEventDto> events = new ArrayList<>();
        int artifactCounter = 0;
        for (ParsedBoltArtifact artifact : artifacts) {
            artifactCounter++;
            String artifactId = resolveArtifactId(artifact, artifactCounter);
            if (openedArtifacts.add(artifactId)) {
                events.add(mapper.artifactOpen(traceId, runId, artifactId, nextSequence(), artifact.getTitle()));
            }
            emitActionsForArtifact(events, artifact, artifactId, acceptedIndex, rejectedIndex);
            if (artifact.isComplete() && closedArtifacts.add(artifactId)) {
                events.add(mapper.artifactClose(traceId, runId, artifactId, nextSequence()));
            }
        }
        return events;
    }

    private void emitActionsForArtifact(
            List<StreamEventDto> events,
            ParsedBoltArtifact artifact,
            String artifactId,
            Map<String, ProjectAction> acceptedIndex,
            Map<String, RejectedProjectAction> rejectedIndex) {
        if (artifact.getActions() == null || artifact.getActions().isEmpty()) {
            return;
        }
        int actionCounter = 0;
        for (ParsedBoltAction parsedAction : artifact.getActions()) {
            actionCounter++;
            // 不完整 action 等待下一 segment 补齐；normalizer 同样会跳过。
            if (!parsedAction.isComplete()) {
                continue;
            }
            String actionRef = "action-" + actionCounter;
            String key = artifactId + "::" + actionRef;
            if (!emittedActions.add(key)) {
                continue;
            }
            ProjectAction accepted = acceptedIndex.get(key);
            if (accepted != null) {
                emitAcceptedAction(events, artifactId, actionRef, accepted);
                continue;
            }
            RejectedProjectAction rejected = rejectedIndex.get(key);
            if (rejected != null) {
                events.add(mapper.actionError(
                        traceId,
                        runId,
                        artifactId,
                        actionRef,
                        nextSequence(),
                        rejected.getCode(),
                        rejected.getMessage()));
            }
            // 既未 accepted 也未 rejected：理论上不会发生（normalizer 至少二选一），保险起见静默。
        }
    }

    private void emitAcceptedAction(
            List<StreamEventDto> events,
            String artifactId,
            String actionRef,
            ProjectAction accepted) {
        switch (accepted.getType()) {
            case FILE -> emitFileEvents(events, artifactId, actionRef, accepted);
            case SHELL -> events.add(mapper.shellAction(
                    traceId, runId, artifactId, actionRef, nextSequence(),
                    accepted.getCommand(), accepted.isRequiresApproval()));
            case START -> events.add(mapper.startAction(
                    traceId, runId, artifactId, actionRef, nextSequence(),
                    accepted.getCommand(), accepted.isRequiresApproval()));
        }
    }

    private void emitFileEvents(
            List<StreamEventDto> events,
            String artifactId,
            String actionRef,
            ProjectAction accepted) {
        events.add(mapper.fileOpen(
                traceId, runId, artifactId, actionRef, nextSequence(),
                accepted.getFilePath(), accepted.getOperation()));
        String content = accepted.getContent() == null ? "" : accepted.getContent();
        events.add(mapper.fileDelta(
                traceId, runId, artifactId, actionRef, nextSequence(), content));
        long byteLength = content.getBytes(StandardCharsets.UTF_8).length;
        events.add(mapper.fileClose(
                traceId, runId, artifactId, actionRef, nextSequence(), byteLength, null));
    }

    /**
     * 将 normalizer accepted 列表索引为 "artifactId::actionRef" → ProjectAction，便于 O(1) 查找。
     */
    private Map<String, ProjectAction> indexAccepted(List<ProjectAction> accepted) {
        if (accepted == null || accepted.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, ProjectAction> index = new LinkedHashMap<>(accepted.size());
        for (ProjectAction action : accepted) {
            if (action == null) {
                continue;
            }
            index.put(buildKey(action.getArtifactId(), action.getActionId()), action);
        }
        return index;
    }

    /**
     * rejected 同样索引为 "artifactId::actionRef" → RejectedProjectAction。
     */
    private Map<String, RejectedProjectAction> indexRejected(List<RejectedProjectAction> rejected) {
        if (rejected == null || rejected.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, RejectedProjectAction> index = new LinkedHashMap<>(rejected.size());
        for (RejectedProjectAction r : rejected) {
            if (r == null) {
                continue;
            }
            index.put(buildKey(r.getArtifactId(), r.getActionRef()), r);
        }
        return index;
    }

    private String buildKey(String artifactId, String actionRef) {
        return (artifactId == null ? "" : artifactId) + "::" + (actionRef == null ? "" : actionRef);
    }

    /**
     * 兜底补发：对所有曾 open 但未 close 的 artifact 发射 artifact.close。
     * 适用于流被外部取消 / 异常终止时，避免前端长时间挂着 open。
     */
    public List<StreamEventDto> closeOpenArtifacts() {
        if (!enabled || openedArtifacts.isEmpty()) {
            return Collections.emptyList();
        }
        List<StreamEventDto> events = new ArrayList<>();
        for (String artifactId : openedArtifacts) {
            if (closedArtifacts.add(artifactId)) {
                events.add(mapper.artifactClose(traceId, runId, artifactId, nextSequence()));
            }
        }
        return events;
    }

    private String resolveArtifactId(ParsedBoltArtifact artifact, int counter) {
        String id = artifact.getArtifactId();
        return (id == null || id.isBlank()) ? "artifact-" + counter : id;
    }

    private int nextSequence() {
        return ++sequence;
    }

    /**
     * 识别模型输出的孤立 action 完整闭合片段，用于兼容包裹诊断。
     */
    private boolean containsStandaloneBoltAction(String assistantText) {
        String normalized = assistantText.toLowerCase(java.util.Locale.ROOT);
        return normalized.contains("<boltaction") && normalized.contains("</boltaction>");
    }

    public boolean isEnabled() {
        return enabled;
    }
}
