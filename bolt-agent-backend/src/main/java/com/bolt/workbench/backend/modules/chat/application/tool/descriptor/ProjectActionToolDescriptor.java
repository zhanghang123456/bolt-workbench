package com.bolt.workbench.backend.modules.chat.application.tool.descriptor;

import lombok.Builder;
import lombok.Value;

/**
 * ProjectAction native tool calling 使用的工具描述符。
 * 只冻结工具契约与 schema 摘要，不绑定执行器或外部调用。
 */
@Value
@Builder
public class ProjectActionToolDescriptor {

    /** 对外暴露给 LLM 的工具名称。 */
    String name;

    /** 工具用途描述，透传给 provider 作为 native tool 的说明文本。 */
    String description;

    /** 工具参数 JSON Schema 严格定义，validator 仍是最终安全边界。 */
    String parameterSchemaJson;

    /** parameterSchemaJson 规范化后的 sha256 摘要，用于观测和 prompt snapshot。 */
    String schemaHash;
}
