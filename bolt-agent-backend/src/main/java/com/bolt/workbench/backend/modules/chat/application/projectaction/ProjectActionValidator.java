package com.bolt.workbench.backend.modules.chat.application.projectaction;

import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectAction;
import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectActionValidationResult;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptor;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * ProjectAction v1 唯一校验入口：集中实现路径、字节数、单响应配额与高风险命令判定。
 * Mapper / native adapter 一律调本类，不得在其他模块重复实现限制。
 */
@Component
public class ProjectActionValidator {

    /** 单条相对路径上限，避免 path explosion。 */
    public static final int MAX_PATH_LENGTH = 512;

    /** 单文件 UTF-8 字节上限。2MB 足以覆盖常见代码/配置文件。 */
    public static final long MAX_FILE_BYTES = 2L * 1024 * 1024;

    /** 单响应允许的文件 action 数量。 */
    public static final int MAX_FILES_PER_RESPONSE = 256;

    /** 单响应 projectAction 总 payload 字节上限，防止单次响应撞击下游。 */
    public static final long MAX_PAYLOAD_BYTES = 16L * 1024 * 1024;

    /** 单命令文本上限，避免日志/前端被异常长度拖垮。 */
    public static final int MAX_COMMAND_LENGTH = 4096;

    // 错误码：保持机器可识别短串，message 仅供诊断。
    public static final String CODE_MISSING_FILE_PATH = "MISSING_FILE_PATH";
    public static final String CODE_PATH_EMPTY = "PATH_EMPTY";
    public static final String CODE_PATH_ABSOLUTE = "PATH_ABSOLUTE";
    public static final String CODE_PATH_WINDOWS_DRIVE = "PATH_WINDOWS_DRIVE";
    public static final String CODE_PATH_TRAVERSAL = "PATH_TRAVERSAL";
    public static final String CODE_PATH_CONTROL_CHAR = "PATH_CONTROL_CHAR";
    public static final String CODE_PATH_TOO_LONG = "PATH_TOO_LONG";
    public static final String CODE_PATH_FORBIDDEN = "PATH_FORBIDDEN";
    public static final String CODE_FILE_TOO_LARGE = "FILE_TOO_LARGE";
    public static final String CODE_BINARY_NOT_ALLOWED = "BINARY_NOT_ALLOWED";
    public static final String CODE_FILE_COUNT_EXCEEDED = "FILE_COUNT_EXCEEDED";
    public static final String CODE_PAYLOAD_TOO_LARGE = "PAYLOAD_TOO_LARGE";
    public static final String CODE_COMMAND_EMPTY = "COMMAND_EMPTY";
    public static final String CODE_COMMAND_TOO_LONG = "COMMAND_TOO_LONG";
    public static final String CODE_COMMAND_HIGH_RISK = "COMMAND_HIGH_RISK";
    public static final String CODE_UNSUPPORTED_ACTION_TYPE = "UNSUPPORTED_ACTION_TYPE";

    /** T07 第三阶段：native tool descriptors 集合自身在下发前的校验失败码。 */
    public static final String CODE_TOOL_DESCRIPTOR_INVALID = "TOOL_DESCRIPTOR_INVALID";

    /** T07 第三阶段：LLM 回传 tool-call 的参数 JSON 无法解析或缺必填字段的失败码。 */
    public static final String CODE_TOOL_ARGUMENTS_INVALID = "TOOL_ARGUMENTS_INVALID";

    private static final Pattern WINDOWS_DRIVE_PATTERN = Pattern.compile("^[A-Za-z]:[\\\\/].*");

    // 受保护的文件后缀名，按小写比较。
    private static final List<String> FORBIDDEN_PATH_SUFFIXES = List.of(
            ".env",
            ".pem",
            ".key",
            ".p12",
            ".pfx",
            ".asc",
            ".kdbx");

    // 受保护的文件名 / 路径片段，按小写包含判断。
    private static final List<String> FORBIDDEN_PATH_TOKENS = List.of(
            "id_rsa",
            "id_dsa",
            "id_ecdsa",
            "id_ed25519",
            "authorized_keys",
            ".npmrc",
            ".pypirc",
            ".aws/credentials",
            ".ssh/id_rsa");

    // 高风险命令正则集。使用 \b 边界减少对 npm/pnpm 等普通命令的误判。
    private static final List<Pattern> HIGH_RISK_COMMAND_PATTERNS = List.of(
            // 递归删除绝对路径 / 顶级目录 / 高危目标
            Pattern.compile("(?i)\\brm\\s+-r[f]?\\s+/(\\s|$|\\b)"),
            Pattern.compile("(?i)\\brm\\s+-r[f]?\\s+~"),
            Pattern.compile("(?i)\\brm\\s+-r[f]?\\s+\\*"),
            Pattern.compile("(?i)\\brm\\s+-r[f]?\\s+\\.(\\s|$)"),
            // fork bomb
            Pattern.compile(":\\(\\)\\s*\\{"),
            // 格式化 / 原块写入
            Pattern.compile("(?i)\\bmkfs\\b"),
            Pattern.compile("(?i)\\bdd\\s+if="),
            Pattern.compile("(?i)>\\s*/dev/sd[a-z]"),
            // 主机状态
            Pattern.compile("(?i)\\bshutdown\\b"),
            Pattern.compile("(?i)\\breboot\\b"),
            Pattern.compile("(?i)\\bhalt\\b"),
            Pattern.compile("(?i)\\bpoweroff\\b"),
            // 权限改写
            Pattern.compile("(?i)\\bchmod\\s+777\\s+/"),
            Pattern.compile("(?i)\\bchown\\s+-r\\s+/"),
            // 递归移动到绝对路径
            Pattern.compile("(?i)\\bmv\\s+-r[f]?\\s+/"));

    // 下载后立即执行：命中“下载 + 管道执行”才拒绝，避免误伤普通下载。
    private static final List<Pattern> PIPED_EXECUTION_PATTERNS = List.of(
            Pattern.compile("(?i)\\b(curl|wget|fetch)\\b[^|]*\\|\\s*(sh|bash|zsh|fish|powershell|pwsh)\\b"),
            Pattern.compile("(?i)\\beval\\s*\\(?\\s*\\$\\("));

    // 凭证回传：读取凭证文件 / 环境变量 → 外部 endpoint。
    private static final List<Pattern> CREDENTIAL_EXFIL_PATTERNS = List.of(
            Pattern.compile("(?i)cat\\s+/etc/(passwd|shadow|sudoers)"),
            Pattern.compile("(?i)(printenv|env)\\s*\\|\\s*(curl|wget|nc)\\b"),
            Pattern.compile("(?i)cat\\s+[^|]*\\.env[^|]*\\|\\s*(curl|wget|nc)\\b"));

    /**
     * 校验 file action 的 filePath，集中处理空、绝对、穿越、占位、控制字符、超长与凭证路径。
     */
    public ProjectActionValidationResult validateFilePath(String filePath) {
        if (filePath == null) {
            return ProjectActionValidationResult.rejected(
                    CODE_MISSING_FILE_PATH, "filePath is required for file action");
        }
        if (filePath.isEmpty()) {
            return ProjectActionValidationResult.rejected(
                    CODE_PATH_EMPTY, "filePath must not be empty");
        }
        if (filePath.length() > MAX_PATH_LENGTH) {
            return ProjectActionValidationResult.rejected(
                    CODE_PATH_TOO_LONG, "filePath length exceeds " + MAX_PATH_LENGTH);
        }
        for (int i = 0; i < filePath.length(); i++) {
            char c = filePath.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return ProjectActionValidationResult.rejected(
                        CODE_PATH_CONTROL_CHAR, "filePath contains a control character");
            }
        }
        char first = filePath.charAt(0);
        if (first == '/' || first == '\\') {
            return ProjectActionValidationResult.rejected(
                    CODE_PATH_ABSOLUTE, "filePath must be relative");
        }
        if (WINDOWS_DRIVE_PATTERN.matcher(filePath).matches()) {
            return ProjectActionValidationResult.rejected(
                    CODE_PATH_WINDOWS_DRIVE, "filePath must not use a Windows drive prefix");
        }
        String normalized = filePath.replace('\\', '/');
        for (String segment : normalized.split("/")) {
            if ("..".equals(segment)) {
                return ProjectActionValidationResult.rejected(
                        CODE_PATH_TRAVERSAL, "filePath contains '..' traversal segment");
            }
        }
        String lower = normalized.toLowerCase(Locale.ROOT);
        String fileName = lower.contains("/") ? lower.substring(lower.lastIndexOf('/') + 1) : lower;
        for (String suffix : FORBIDDEN_PATH_SUFFIXES) {
            if (fileName.endsWith(suffix)) {
                return ProjectActionValidationResult.rejected(
                        CODE_PATH_FORBIDDEN, "filePath points to a forbidden credential file");
            }
        }
        for (String token : FORBIDDEN_PATH_TOKENS) {
            if (lower.contains(token)) {
                return ProjectActionValidationResult.rejected(
                        CODE_PATH_FORBIDDEN, "filePath points to a forbidden credential file");
            }
        }
        return ProjectActionValidationResult.accepted();
    }

    /**
     * 校验 file action 的文本内容：拒绝 NUL 伪装二进制以及超限字节数。
     * null 视为“还未接收到内容”，不在本层拒绝（parser 会控制是否交付 normalizer）。
     */
    public ProjectActionValidationResult validateFileContent(String content) {
        if (content == null) {
            return ProjectActionValidationResult.accepted();
        }
        if (content.indexOf('\u0000') >= 0) {
            return ProjectActionValidationResult.rejected(
                    CODE_BINARY_NOT_ALLOWED, "binary content is not allowed via text file.delta");
        }
        long bytes = content.getBytes(StandardCharsets.UTF_8).length;
        if (bytes > MAX_FILE_BYTES) {
            return ProjectActionValidationResult.rejected(
                    CODE_FILE_TOO_LARGE, "file content exceeds " + MAX_FILE_BYTES + " bytes");
        }
        return ProjectActionValidationResult.accepted();
    }

    /**
     * 校验单响应级配额：文件数量与 payload 总字节数。
     */
    public ProjectActionValidationResult validateArtifactQuota(int fileCount, long totalPayloadBytes) {
        if (fileCount > MAX_FILES_PER_RESPONSE) {
            return ProjectActionValidationResult.rejected(
                    CODE_FILE_COUNT_EXCEEDED, "file count exceeds " + MAX_FILES_PER_RESPONSE);
        }
        if (totalPayloadBytes > MAX_PAYLOAD_BYTES) {
            return ProjectActionValidationResult.rejected(
                    CODE_PAYLOAD_TOO_LARGE, "payload bytes exceeds " + MAX_PAYLOAD_BYTES);
        }
        return ProjectActionValidationResult.accepted();
    }

    /**
     * 校验 shell / start 命令：空、超长、高风险一律拒绝。
     * 高风险命令由三组规则联合识别：直接高危正则 / 下载后执行 / 凭证回传。
     */
    public ProjectActionValidationResult validateCommand(String command) {
        if (command == null || command.isBlank()) {
            return ProjectActionValidationResult.rejected(
                    CODE_COMMAND_EMPTY, "command must not be blank");
        }
        if (command.length() > MAX_COMMAND_LENGTH) {
            return ProjectActionValidationResult.rejected(
                    CODE_COMMAND_TOO_LONG, "command length exceeds " + MAX_COMMAND_LENGTH);
        }
        for (Pattern pattern : HIGH_RISK_COMMAND_PATTERNS) {
            if (pattern.matcher(command).find()) {
                return ProjectActionValidationResult.rejected(
                        CODE_COMMAND_HIGH_RISK, "command is rejected by high risk policy");
            }
        }
        for (Pattern pattern : PIPED_EXECUTION_PATTERNS) {
            if (pattern.matcher(command).find()) {
                return ProjectActionValidationResult.rejected(
                        CODE_COMMAND_HIGH_RISK, "command pipes a download into a shell");
            }
        }
        for (Pattern pattern : CREDENTIAL_EXFIL_PATTERNS) {
            if (pattern.matcher(command).find()) {
                return ProjectActionValidationResult.rejected(
                        CODE_COMMAND_HIGH_RISK, "command attempts to leak credentials");
            }
        }
        return ProjectActionValidationResult.accepted();
    }

    /**
     * 一站式校验：根据 action 类型分派到 file / command 具体规则。
     */
    public ProjectActionValidationResult validate(ProjectAction action) {
        if (action == null || action.getType() == null) {
            return ProjectActionValidationResult.rejected(
                    CODE_UNSUPPORTED_ACTION_TYPE, "project action type is missing");
        }
        return switch (action.getType()) {
            case FILE -> {
                ProjectActionValidationResult pathResult = validateFilePath(action.getFilePath());
                if (pathResult.isRejected()) {
                    yield pathResult;
                }
                yield validateFileContent(action.getContent());
            }
            case SHELL, START -> validateCommand(action.getCommand());
        };
    }

    /**
     * native descriptor 出闸校验：在向 LLM gateway 下发前确认 BASIC_SET 名称与严格 schema 必备字段。
     * 任何缺失都返回拒绝；上游只能关闭 native mode，不得自动回退文本项目动作协议。
     */
    public ProjectActionValidationResult validateMinimalToolDescriptorSet(
            List<ProjectActionToolDescriptor> descriptors) {
        if (descriptors == null || descriptors.isEmpty()) {
            return ProjectActionValidationResult.rejected(
                    CODE_TOOL_DESCRIPTOR_INVALID, "tool descriptors must not be empty");
        }
        Set<String> seen = new HashSet<>();
        for (ProjectActionToolDescriptor descriptor : descriptors) {
            if (descriptor == null) {
                return ProjectActionValidationResult.rejected(
                        CODE_TOOL_DESCRIPTOR_INVALID, "tool descriptor entry must not be null");
            }
            String name = descriptor.getName();
            if (name == null || name.isBlank()) {
                return ProjectActionValidationResult.rejected(
                        CODE_TOOL_DESCRIPTOR_INVALID, "tool descriptor name must not be blank");
            }
            if (!seen.add(name)) {
                return ProjectActionValidationResult.rejected(
                        CODE_TOOL_DESCRIPTOR_INVALID, "duplicate tool descriptor name: " + name);
            }
            String schema = descriptor.getParameterSchemaJson();
            if (schema == null || schema.isBlank()) {
                return ProjectActionValidationResult.rejected(
                        CODE_TOOL_DESCRIPTOR_INVALID,
                        "tool descriptor schema must not be blank: " + name);
            }
            switch (name) {
                case ProjectActionToolDescriptors.PROJECT_DECLARE_MANIFEST -> {
                    if (!schema.contains("\"schemaVersion\"")
                            || !schema.contains("\"requiredFiles\"")
                            || !schema.contains("\"type\": \"array\"")
                            || !schema.contains("\"items\"")
                            || !schema.contains("\"additionalProperties\"")) {
                        return ProjectActionValidationResult.rejected(
                                CODE_TOOL_DESCRIPTOR_INVALID,
                                "project_declare_manifest schema must declare requiredFiles string array");
                    }
                }
                case ProjectActionToolDescriptors.PROJECT_WRITE_FILE -> {
                    if (!schema.contains("\"schemaVersion\"")
                            || !schema.contains("\"filePath\"")
                            || !schema.contains("\"operation\"")
                            || !schema.contains("\"content\"")
                            || !schema.contains("\"additionalProperties\"")
                            || !schema.contains("\"write\"")) {
                        return ProjectActionValidationResult.rejected(
                                CODE_TOOL_DESCRIPTOR_INVALID,
                                "project_write_file schema must declare strict project-action.v1 write fields");
                    }
                }
                case ProjectActionToolDescriptors.PROJECT_RUN_COMMAND -> {
                    if (!schema.contains("\"schemaVersion\"")
                            || !schema.contains("\"command\"")
                            || !schema.contains("\"additionalProperties\"")) {
                        return ProjectActionValidationResult.rejected(
                                CODE_TOOL_DESCRIPTOR_INVALID,
                                "project_run_command schema must declare strict project-action.v1 command fields");
                    }
                }
                default -> {
                    return ProjectActionValidationResult.rejected(
                            CODE_TOOL_DESCRIPTOR_INVALID,
                            "unknown tool descriptor name: " + name);
                }
            }
        }
        if (!seen.contains(ProjectActionToolDescriptors.PROJECT_DECLARE_MANIFEST)
                || !seen.contains(ProjectActionToolDescriptors.PROJECT_WRITE_FILE)
                || !seen.contains(ProjectActionToolDescriptors.PROJECT_RUN_COMMAND)) {
            return ProjectActionValidationResult.rejected(
                    CODE_TOOL_DESCRIPTOR_INVALID,
                    "BASIC_SET must contain project_declare_manifest, project_write_file and project_run_command");
        }
        return ProjectActionValidationResult.accepted();
    }
}
