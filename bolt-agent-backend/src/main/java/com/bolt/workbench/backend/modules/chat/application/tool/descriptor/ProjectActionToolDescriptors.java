package com.bolt.workbench.backend.modules.chat.application.tool.descriptor;

import java.util.List;

/**
 * ProjectAction v1 native tool calling 灰度阶段冻结的最小工具集合。
 * 这里只暴露名称与参数 schema 占位，真实的参数校验由 T04 validator 负责。
 */
public final class ProjectActionToolDescriptors {

    /** 文件写入工具名，须与 T01 ProjectAction v1 契约的 file action 对齐。 */
    public static final String PROJECT_WRITE_FILE = "project_write_file";

    /** 命令执行工具名，须与 T01 ProjectAction v1 契约的 shell action 对齐。 */
    public static final String PROJECT_RUN_COMMAND = "project_run_command";

    /** 文件写入工具最小参数 schema 占位，仅冻结字段名，真实校验留给后续阶段。 */
    public static final String PROJECT_WRITE_FILE_SCHEMA_JSON =
            "{\"type\":\"object\",\"properties\":{\"filePath\":{\"type\":\"string\"},\"content\":{\"type\":\"string\"}},\"required\":[\"filePath\",\"content\"]}";

    /** 命令执行工具最小参数 schema 占位，仅冻结字段名，真实校验留给后续阶段。 */
    public static final String PROJECT_RUN_COMMAND_SCHEMA_JSON =
            "{\"type\":\"object\",\"properties\":{\"command\":{\"type\":\"string\"}},\"required\":[\"command\"]}";

    /** project_write_file 工具描述符占位实例。 */
    public static final ProjectActionToolDescriptor WRITE_FILE = ProjectActionToolDescriptor.builder()
            .name(PROJECT_WRITE_FILE)
            .parameterSchemaJson(PROJECT_WRITE_FILE_SCHEMA_JSON)
            .build();

    /** project_run_command 工具描述符占位实例。 */
    public static final ProjectActionToolDescriptor RUN_COMMAND = ProjectActionToolDescriptor.builder()
            .name(PROJECT_RUN_COMMAND)
            .parameterSchemaJson(PROJECT_RUN_COMMAND_SCHEMA_JSON)
            .build();

    /** 当前阶段冻结的最小描述符集合，供能力闸门下游引用。 */
    public static final List<ProjectActionToolDescriptor> MINIMAL_SET = List.of(WRITE_FILE, RUN_COMMAND);

    private ProjectActionToolDescriptors() {
        // 工具常量类，禁止实例化。
    }
}
