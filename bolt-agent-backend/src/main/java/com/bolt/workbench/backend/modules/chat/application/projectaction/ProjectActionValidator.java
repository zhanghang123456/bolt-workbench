package com.bolt.workbench.backend.modules.chat.application.projectaction;

import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectAction;
import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectActionValidationResult;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptor;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import java.util.ArrayList;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 集中校验 ProjectAction 的路径、大小、数量和高风险命令限制。
 */
@Component
public class ProjectActionValidator {

    private static final String PROJECT_ROOT = "/home/project";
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

    // 错误码常量，供调用方按短码识别失败类型。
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

    /** tool descriptor 集合校验失败时使用的错误码。 */
    public static final String CODE_TOOL_DESCRIPTOR_INVALID = "TOOL_DESCRIPTOR_INVALID";

    /** tool call 参数缺失或无法解析时使用的错误码。 */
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
     * 归一化并校验 file action 的 filePath，处理空值、绝对路径、穿越、控制字符、超长和敏感路径。
     */
    public ProjectActionPathNormalizationResult normalizeFilePath(String filePath) {
        if (filePath == null) {
            return ProjectActionPathNormalizationResult.rejected(
                    CODE_MISSING_FILE_PATH, "filePath is required for file action");
        }
        String normalizedInput = filePath.replace('\\', '/');
        if (normalizedInput.isBlank()) {
            return ProjectActionPathNormalizationResult.rejected(
                    CODE_PATH_EMPTY, "filePath must not be empty");
        }
        if (normalizedInput.length() > MAX_PATH_LENGTH) {
            return ProjectActionPathNormalizationResult.rejected(
                    CODE_PATH_TOO_LONG, "filePath length exceeds " + MAX_PATH_LENGTH);
        }
        for (int i = 0; i < normalizedInput.length(); i++) {
            char c = normalizedInput.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return ProjectActionPathNormalizationResult.rejected(
                        CODE_PATH_CONTROL_CHAR, "filePath contains a control character");
            }
        }
        if (WINDOWS_DRIVE_PATTERN.matcher(normalizedInput).matches()) {
            return ProjectActionPathNormalizationResult.rejected(
                    CODE_PATH_WINDOWS_DRIVE, "filePath must not use a Windows drive prefix");
        }

        String stripped = stripProjectRootPrefix(normalizedInput);
        if (stripped == null) {
            return ProjectActionPathNormalizationResult.rejected(
                    CODE_PATH_ABSOLUTE, "filePath must be inside the project root and project-relative");
        }

        String normalized = canonicalizeProjectRelativePath(stripped);
        if (normalized.isEmpty()) {
            return ProjectActionPathNormalizationResult.rejected(
                    CODE_PATH_EMPTY, "filePath resolves to an empty project-relative path");
        }
        for (String segment : normalized.split("/")) {
            if ("..".equals(segment)) {
                return ProjectActionPathNormalizationResult.rejected(
                        CODE_PATH_TRAVERSAL, "filePath contains '..' traversal segment");
            }
        }

        String lower = normalized.toLowerCase(Locale.ROOT);
        String fileName = lower.contains("/") ? lower.substring(lower.lastIndexOf('/') + 1) : lower;
        for (String suffix : FORBIDDEN_PATH_SUFFIXES) {
            if (fileName.endsWith(suffix)) {
                return ProjectActionPathNormalizationResult.rejected(
                        CODE_PATH_FORBIDDEN, "filePath points to a forbidden credential file");
            }
        }
        for (String token : FORBIDDEN_PATH_TOKENS) {
            if (lower.contains(token)) {
                return ProjectActionPathNormalizationResult.rejected(
                        CODE_PATH_FORBIDDEN, "filePath points to a forbidden credential file");
            }
        }
        return ProjectActionPathNormalizationResult.accepted(normalized);
    }

    /**
     * 旧入口保留：继续返回 ProjectActionValidationResult，但内部复用新的归一化入口。
     */
    public ProjectActionValidationResult validateFilePath(String filePath) {
        ProjectActionPathNormalizationResult pathResult = normalizeFilePath(filePath);
        if (pathResult.isAccepted()) {
            return ProjectActionValidationResult.accepted();
        }
        return ProjectActionValidationResult.rejected(pathResult.getErrorCode(), pathResult.getErrorMessage());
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
                ProjectActionPathNormalizationResult pathResult = normalizeFilePath(action.getFilePath());
                if (pathResult.isRejected()) {
                    yield ProjectActionValidationResult.rejected(
                            pathResult.getErrorCode(), pathResult.getErrorMessage());
                }
                yield validateFileContent(action.getContent());
            }
            case SHELL, START -> validateCommand(action.getCommand());
        };
    }

    /**
     * native descriptor 出闸校验：在向 LLM gateway 下发前确认 ACTIVE_SET 名称与严格 schema 必备字段。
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
                case ProjectActionToolDescriptors.READ_FILE -> {
                    if (!schema.contains("\"filePath\"")
                            || !schema.contains("\"additionalProperties\"")) {
                        return ProjectActionValidationResult.rejected(
                                CODE_TOOL_DESCRIPTOR_INVALID,
                                "read_file schema must declare strict read-file fields");
                    }
                }
                case ProjectActionToolDescriptors.WRITE_FILE -> {
                    if (!schema.contains("\"filePath\"")
                            || !schema.contains("\"content\"")
                            || !schema.contains("\"additionalProperties\"")) {
                        return ProjectActionValidationResult.rejected(
                                CODE_TOOL_DESCRIPTOR_INVALID,
                                "write_file schema must declare strict write-file fields");
                    }
                }
                case ProjectActionToolDescriptors.RUN_COMMAND -> {
                    if (!schema.contains("\"command\"")
                            || !schema.contains("\"additionalProperties\"")) {
                        return ProjectActionValidationResult.rejected(
                                CODE_TOOL_DESCRIPTOR_INVALID,
                                "run_command schema must declare strict command fields");
                    }
                }
                default -> {
                    return ProjectActionValidationResult.rejected(
                            CODE_TOOL_DESCRIPTOR_INVALID,
                            "unknown tool descriptor name: " + name);
                }
            }
        }
        if (!seen.contains(ProjectActionToolDescriptors.READ_FILE)
                || !seen.contains(ProjectActionToolDescriptors.WRITE_FILE)
                || !seen.contains(ProjectActionToolDescriptors.RUN_COMMAND)) {
            return ProjectActionValidationResult.rejected(
                    CODE_TOOL_DESCRIPTOR_INVALID,
                    "ACTIVE_SET must contain read_file, write_file, and run_command");
        }
        return ProjectActionValidationResult.accepted();
    }

    private String stripProjectRootPrefix(String normalizedInput) {
        if (PROJECT_ROOT.equals(normalizedInput)) {
            return "";
        }
        if (normalizedInput.startsWith(PROJECT_ROOT + "/")) {
            return normalizedInput.substring(PROJECT_ROOT.length() + 1);
        }
        if (normalizedInput.startsWith("/")) {
            return null;
        }
        return normalizedInput;
    }

    private String canonicalizeProjectRelativePath(String path) {
        List<String> segments = new ArrayList<>();
        for (String segment : path.split("/")) {
            if (segment.isEmpty() || ".".equals(segment)) {
                continue;
            }
            segments.add(segment);
        }
        return String.join("/", segments);
    }
}
