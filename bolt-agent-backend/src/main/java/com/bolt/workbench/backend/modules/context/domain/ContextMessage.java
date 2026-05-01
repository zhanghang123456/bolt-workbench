package com.bolt.workbench.backend.modules.context.domain;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 承载 Context 阶段使用的最小消息模型，同时保留原始 content 与 annotation 结构供解析器处理。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ContextMessage {

    private String id;
    private ContextMessageRole role;
    private Object content;
    private List<Object> annotations = new ArrayList<>();
}
