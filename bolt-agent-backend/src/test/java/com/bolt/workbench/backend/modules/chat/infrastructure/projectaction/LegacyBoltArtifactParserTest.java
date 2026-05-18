package com.bolt.workbench.backend.modules.chat.infrastructure.projectaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * LegacyBoltArtifactParser 单元测试：覆盖完整、多 action、多 artifact 与不完整标签场景。
 */
class LegacyBoltArtifactParserTest {

    private final LegacyBoltArtifactParser parser = new LegacyBoltArtifactParser();

    @Test
    void shouldReturnEmptyForBlankInput() {
        assertTrue(parser.parse(null).isEmpty());
        assertTrue(parser.parse("").isEmpty());
        assertTrue(parser.parse("平文本，没有任何标签。").isEmpty());
    }

    @Test
    void shouldParseSingleFileAction() {
        String text = "<boltArtifact id=\"x\" title=\"Demo\">"
                + "<boltAction type=\"file\" filePath=\"src/App.tsx\">hello</boltAction>"
                + "</boltArtifact>";
        List<ParsedBoltArtifact> artifacts = parser.parse(text);
        assertEquals(1, artifacts.size());
        ParsedBoltArtifact artifact = artifacts.get(0);
        assertTrue(artifact.isComplete());
        assertEquals("x", artifact.getArtifactId());
        assertEquals("Demo", artifact.getTitle());
        assertEquals(1, artifact.getActions().size());
        ParsedBoltAction action = artifact.getActions().get(0);
        assertEquals("file", action.getType());
        assertEquals("src/App.tsx", action.getAttributes().get("filepath"));
        assertEquals("hello", action.getContent());
        assertTrue(action.isComplete());
    }

    @Test
    void shouldParseMultipleActionsWithinOneArtifact() {
        String text = "<boltArtifact id=\"a\">"
                + "<boltAction type=\"file\" filePath=\"a.txt\">A</boltAction>"
                + "<boltAction type=\"shell\">npm install</boltAction>"
                + "</boltArtifact>";
        List<ParsedBoltArtifact> artifacts = parser.parse(text);
        assertEquals(1, artifacts.size());
        assertEquals(2, artifacts.get(0).getActions().size());
        assertEquals("file", artifacts.get(0).getActions().get(0).getType());
        assertEquals("shell", artifacts.get(0).getActions().get(1).getType());
        assertEquals("npm install", artifacts.get(0).getActions().get(1).getContent());
    }

    @Test
    void shouldParseMultipleArtifacts() {
        String text = "头部描述"
                + "<boltArtifact id=\"first\"><boltAction type=\"file\" filePath=\"a.txt\">A</boltAction></boltArtifact>"
                + "分隔文本"
                + "<boltArtifact id=\"second\"><boltAction type=\"shell\">echo hi</boltAction></boltArtifact>";
        List<ParsedBoltArtifact> artifacts = parser.parse(text);
        assertEquals(2, artifacts.size());
        assertEquals("first", artifacts.get(0).getArtifactId());
        assertEquals("second", artifacts.get(1).getArtifactId());
        assertTrue(artifacts.get(0).isComplete());
        assertTrue(artifacts.get(1).isComplete());
    }

    @Test
    void shouldHandleArtifactWithoutClosingTag() {
        String text = "<boltArtifact id=\"open\"><boltAction type=\"file\" filePath=\"a.txt\">A</boltAction>";
        List<ParsedBoltArtifact> artifacts = parser.parse(text);
        assertEquals(1, artifacts.size());
        assertFalse(artifacts.get(0).isComplete());
        assertEquals(1, artifacts.get(0).getActions().size());
        assertTrue(artifacts.get(0).getActions().get(0).isComplete());
    }

    @Test
    void shouldHandleActionWithoutClosingTag() {
        String text = "<boltArtifact id=\"a\"><boltAction type=\"file\" filePath=\"a.txt\">partial body";
        List<ParsedBoltArtifact> artifacts = parser.parse(text);
        assertEquals(1, artifacts.size());
        ParsedBoltArtifact artifact = artifacts.get(0);
        assertFalse(artifact.isComplete());
        assertEquals(1, artifact.getActions().size());
        ParsedBoltAction action = artifact.getActions().get(0);
        assertFalse(action.isComplete());
        assertEquals("partial body", action.getContent());
    }

    @Test
    void shouldKeepRawContentIncludingNewlines() {
        String text = "<boltArtifact id=\"x\">"
                + "<boltAction type=\"file\" filePath=\"src/index.ts\">\nconsole.log('hi');\n</boltAction>"
                + "</boltArtifact>";
        List<ParsedBoltArtifact> artifacts = parser.parse(text);
        ParsedBoltAction action = artifacts.get(0).getActions().get(0);
        assertEquals("\nconsole.log('hi');\n", action.getContent());
    }

    @Test
    void shouldNotMatchUnrelatedTagPrefixes() {
        String text = "<boltArtifactual>not me</boltArtifactual>";
        assertTrue(parser.parse(text).isEmpty());
    }

    @Test
    void shouldIgnoreActionsWithoutMatchingArtifact() {
        // 裸 boltAction 不在 artifact 外部包裹，不会被当作 artifact。
        String text = "<boltAction type=\"file\" filePath=\"a.txt\">A</boltAction>";
        assertTrue(parser.parse(text).isEmpty());
    }

    @Test
    void shouldCaptureMissingFilePathAsNull() {
        String text = "<boltArtifact id=\"x\">"
                + "<boltAction type=\"file\">body</boltAction>"
                + "</boltArtifact>";
        ParsedBoltAction action = parser.parse(text).get(0).getActions().get(0);
        assertEquals("file", action.getType());
        assertNull(action.getAttributes().get("filepath"));
    }
}
