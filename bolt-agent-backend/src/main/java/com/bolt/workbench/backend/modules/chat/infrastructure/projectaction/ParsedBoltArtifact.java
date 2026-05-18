package com.bolt.workbench.backend.modules.chat.infrastructure.projectaction;

import java.util.List;
import lombok.Builder;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 原始 <boltArtifact> 解析产物：保留 id / title 属性，以及其中包含的 boltAction 列表。
 */
@Getter
@Builder
@RequiredArgsConstructor
public class ParsedBoltArtifact {

    /** boltArtifact id 属性，可能为 null；normalizer 负责补齐。 */
    private final String artifactId;

    /** boltArtifact title 属性，可能为 null。 */
    private final String title;

    /** 包含的 boltAction 列表，保持出现顺序。 */
    private final List<ParsedBoltAction> actions;

    /** 是否已遇到 </boltArtifact> 闭合；不完整不会抛错但会被下游跳过。 */
    private final boolean complete;
}
