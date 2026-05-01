package com.bolt.workbench.backend.modules.context.infrastructure.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bolt.workbench.backend.common.exception.BizException;
import org.junit.jupiter.api.Test;

class UpdateContextBufferResponseParserTest {

    private final UpdateContextBufferResponseParser parser = new UpdateContextBufferResponseParser();

    @Test
    void shouldParseIncludeAndExcludePathsFromLegacyResponse() {
        UpdateContextBufferResponseParser.ParsedUpdateContextBuffer parsed =
                parser.parse("""
                        ignored prefix
                        <updateContextBuffer>
                            <includeFile path="src/App.tsx"/>
                            <excludeFile path="/home/project/src/Old.tsx"/>
                        </updateContextBuffer>
                        ignored suffix
                        """);

        assertThat(parsed.includePaths()).containsExactly("src/App.tsx");
        assertThat(parsed.excludePaths()).containsExactly("/home/project/src/Old.tsx");
    }

    @Test
    void shouldFailWhenUpdateContextBufferBlockMissing() {
        assertThatThrownBy(() -> parser.parse("<includeFile path=\"src/App.tsx\"/>"))
                .isInstanceOf(BizException.class)
                .hasMessage("Invalid updateContextBuffer response");
    }
}
