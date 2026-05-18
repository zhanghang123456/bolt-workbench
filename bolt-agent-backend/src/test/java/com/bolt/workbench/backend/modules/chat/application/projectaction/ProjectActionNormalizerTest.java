package com.bolt.workbench.backend.modules.chat.application.projectaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectAction;
import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectActionType;
import com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.LegacyBoltArtifactParser;
import com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.ParsedBoltAction;
import com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.ParsedBoltArtifact;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * ProjectActionNormalizer 单元测试：覆盖归一化、拒绝、配额、不支持类型与与 parser 集成。
 */
class ProjectActionNormalizerTest {

    private final ProjectActionValidator validator = new ProjectActionValidator();
    private final ProjectActionNormalizer normalizer = new ProjectActionNormalizer(validator);
    private final LegacyBoltArtifactParser parser = new LegacyBoltArtifactParser();

    @Test
    void shouldReturnEmptyResultForNullOrEmpty() {
        NormalizationResult result = normalizer.normalize(null);
        assertTrue(result.getAccepted().isEmpty());
        assertTrue(result.getRejected().isEmpty());
        result = normalizer.normalize(List.of());
        assertTrue(result.getAccepted().isEmpty());
    }

    @Test
    void shouldAcceptSimpleFileAction() {
        ParsedBoltArtifact artifact = artifact("x",
                action("file", attrs("filepath", "src/App.tsx"), "\nhello\n", true));
        NormalizationResult result = normalizer.normalize(List.of(artifact));
        assertEquals(1, result.getAccepted().size());
        ProjectAction pa = result.getAccepted().get(0);
        assertEquals(ProjectActionType.FILE, pa.getType());
        assertEquals("x", pa.getArtifactId());
        assertEquals("action-1", pa.getActionId());
        assertEquals("src/App.tsx", pa.getFilePath());
        assertEquals("write", pa.getOperation());
        // 首尾换行被 strip
        assertEquals("hello", pa.getContent());
        assertFalse(pa.isRequiresApproval());
    }

    @Test
    void shouldRejectFileActionWithoutFilePath() {
        ParsedBoltArtifact artifact = artifact("x",
                action("file", attrs(), "body", true));
        NormalizationResult result = normalizer.normalize(List.of(artifact));
        assertTrue(result.getAccepted().isEmpty());
        assertEquals(1, result.getRejected().size());
        assertEquals(ProjectActionValidator.CODE_MISSING_FILE_PATH,
                result.getRejected().get(0).getCode());
    }

    @Test
    void shouldRejectAbsolutePath() {
        ParsedBoltArtifact artifact = artifact("x",
                action("file", attrs("filepath", "/etc/passwd"), "x", true));
        NormalizationResult result = normalizer.normalize(List.of(artifact));
        assertEquals(ProjectActionValidator.CODE_PATH_ABSOLUTE,
                result.getRejected().get(0).getCode());
    }

    @Test
    void shouldAcceptShellWithApprovalDefault() {
        ParsedBoltArtifact artifact = artifact("x",
                action("shell", attrs(), " npm install ", true));
        NormalizationResult result = normalizer.normalize(List.of(artifact));
        assertEquals(1, result.getAccepted().size());
        ProjectAction pa = result.getAccepted().get(0);
        assertEquals(ProjectActionType.SHELL, pa.getType());
        // command trim
        assertEquals("npm install", pa.getCommand());
        assertTrue(pa.isRequiresApproval());
    }

    @Test
    void shouldRejectHighRiskShell() {
        ParsedBoltArtifact artifact = artifact("x",
                action("shell", attrs(), "rm -rf /", true));
        NormalizationResult result = normalizer.normalize(List.of(artifact));
        assertTrue(result.getAccepted().isEmpty());
        assertEquals(ProjectActionValidator.CODE_COMMAND_HIGH_RISK,
                result.getRejected().get(0).getCode());
    }

    @Test
    void shouldRejectUnsupportedType() {
        ParsedBoltArtifact artifact = artifact("x",
                action("supabase", attrs("operation", "migration"), "sql", true));
        NormalizationResult result = normalizer.normalize(List.of(artifact));
        assertTrue(result.getAccepted().isEmpty());
        assertEquals(ProjectActionValidator.CODE_UNSUPPORTED_ACTION_TYPE,
                result.getRejected().get(0).getCode());
        assertEquals("supabase", result.getRejected().get(0).getRawType());
    }

    @Test
    void shouldSkipIncompleteActionSilently() {
        ParsedBoltArtifact artifact = artifact("x",
                action("file", attrs("filepath", "a.txt"), "partial", false));
        NormalizationResult result = normalizer.normalize(List.of(artifact));
        assertTrue(result.getAccepted().isEmpty());
        assertTrue(result.getRejected().isEmpty());
    }

    @Test
    void shouldFallbackArtifactIdWhenMissing() {
        ParsedBoltArtifact artifact = ParsedBoltArtifact.builder()
                .artifactId(null)
                .title(null)
                .actions(List.of(action("file", attrs("filepath", "a.txt"), "hi", true)))
                .complete(true)
                .build();
        NormalizationResult result = normalizer.normalize(List.of(artifact));
        assertEquals("artifact-1", result.getAccepted().get(0).getArtifactId());
    }

    @Test
    void shouldRejectFileCountExceedingQuota() {
        // 构造 257 个有效 file action，预期第 257 个被 quota 拒绝。
        int limit = ProjectActionValidator.MAX_FILES_PER_RESPONSE;
        ParsedBoltAction[] actions = new ParsedBoltAction[limit + 1];
        for (int i = 0; i < actions.length; i++) {
            actions[i] = action("file", attrs("filepath", "src/f" + i + ".ts"), "x", true);
        }
        ParsedBoltArtifact artifact = ParsedBoltArtifact.builder()
                .artifactId("x")
                .actions(List.of(actions))
                .complete(true)
                .build();
        NormalizationResult result = normalizer.normalize(List.of(artifact));
        assertEquals(limit, result.getAccepted().size());
        assertEquals(1, result.getRejected().size());
        assertEquals(ProjectActionValidator.CODE_FILE_COUNT_EXCEEDED,
                result.getRejected().get(0).getCode());
    }

    @Test
    void shouldIntegrateWithParserEndToEnd() {
        String text = "<boltArtifact id=\"demo\" title=\"代码包\">"
                + "<boltAction type=\"file\" filePath=\"src/index.ts\">\nconst x = 1;\n</boltAction>"
                + "<boltAction type=\"shell\">pnpm install</boltAction>"
                + "<boltAction type=\"shell\">rm -rf /</boltAction>"
                + "<boltAction type=\"supabase\" operation=\"migration\">SELECT 1;</boltAction>"
                + "</boltArtifact>";
        NormalizationResult result = normalizer.normalize(parser.parse(text));
        assertEquals(2, result.getAccepted().size(), "file + benign shell 应被接受");
        assertEquals(2, result.getRejected().size(), "高风险 + 不支持类型应被拒绝");
        assertEquals(ProjectActionType.FILE, result.getAccepted().get(0).getType());
        assertEquals("const x = 1;", result.getAccepted().get(0).getContent());
        assertEquals(ProjectActionType.SHELL, result.getAccepted().get(1).getType());
        assertTrue(result.getAccepted().get(1).isRequiresApproval());
    }

    // ===== Helpers =====

    private static Map<String, String> attrs(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    private static ParsedBoltAction action(String type, Map<String, String> attrs, String content, boolean complete) {
        Map<String, String> full = new LinkedHashMap<>(attrs);
        if (type != null) {
            full.put("type", type);
        }
        return ParsedBoltAction.builder()
                .type(type)
                .attributes(full)
                .content(content)
                .complete(complete)
                .build();
    }

    private static ParsedBoltArtifact artifact(String id, ParsedBoltAction... actions) {
        return ParsedBoltArtifact.builder()
                .artifactId(id)
                .actions(List.of(actions))
                .complete(true)
                .build();
    }
}
