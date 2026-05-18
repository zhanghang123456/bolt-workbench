package com.bolt.workbench.backend.modules.chat.application.tool.descriptor;

import lombok.Builder;
import lombok.Value;

/**
 * ProjectAction native tool calling 灰度阶段使用的最小工具描述符。
 * 仅承载工具名与 JSON Schema 占位，不绑定任何执行器或外部调用。
 */
@Value
@Builder
public class ProjectActionToolDescriptor {

    /** 工具名称，对外作为 LLM tool name 暴露，必须与 native tool calling 灰度路径一致。 */
    String name;

    /** 工具参数 JSON Schema 占位字符串，后续阶段才接入校验与执行。 */
    String parameterSchemaJson;
}
