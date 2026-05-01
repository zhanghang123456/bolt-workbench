package com.bolt.workbench.backend.modules.context.domain;

import java.util.List;
import lombok.Value;

/**
 * 表达旧 `codeContext` annotation 的领域视图，保留相对路径文件列表供后续渲染使用。
 */
@Value
public class CodeContextBuffer {

    List<String> files;
}
