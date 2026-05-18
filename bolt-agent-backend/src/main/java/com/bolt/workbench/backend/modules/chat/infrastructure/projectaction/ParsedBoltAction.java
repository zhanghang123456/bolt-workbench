package com.bolt.workbench.backend.modules.chat.infrastructure.projectaction;

import java.util.Map;
import lombok.Builder;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 原始 <boltAction> 解析产物：只包含 XML 层面原始信息，
 * 不做规范化与校验（那些是 normalizer + validator 的职责）。
 */
@Getter
@Builder
@RequiredArgsConstructor
public class ParsedBoltAction {

    /** boltAction 原始 type 属性，保留大小写以便错误设计。 */
    private final String type;

    /** 完整属性 map，键名已小写化以简化下游取值。 */
    private final Map<String, String> attributes;

    /** boltAction 开闭中间原始文本，未做任何 trim。 */
    private final String content;

    /** 是否已遇到 </boltAction> 闭合。不完整动作不应进入 ProjectAction 下游。 */
    private final boolean complete;
}
