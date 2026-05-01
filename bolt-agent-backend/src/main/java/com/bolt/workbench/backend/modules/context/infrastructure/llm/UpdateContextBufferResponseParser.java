package com.bolt.workbench.backend.modules.context.infrastructure.llm;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * 解析旧 XML-like `updateContextBuffer` 响应，保持 include/exclude 协议不变。
 */
@Component
public class UpdateContextBufferResponseParser {

    private static final Pattern ROOT_PATTERN = Pattern.compile("<updateContextBuffer>([\\s\\S]*?)</updateContextBuffer>");
    private static final Pattern INCLUDE_PATTERN = Pattern.compile("<includeFile\\s+path=\"(.*?)\"\\s*/>");
    private static final Pattern EXCLUDE_PATTERN = Pattern.compile("<excludeFile\\s+path=\"(.*?)\"\\s*/>");

    /**
     * 只要求响应中能提取出 `updateContextBuffer` 块，兼容旧实现的宽松解析行为。
     */
    public ParsedUpdateContextBuffer parse(String responseText) {
        if (responseText == null || responseText.isBlank()) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "Invalid updateContextBuffer response");
        }

        Matcher rootMatcher = ROOT_PATTERN.matcher(responseText);
        if (!rootMatcher.find()) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "Invalid updateContextBuffer response");
        }

        String body = rootMatcher.group(1);
        return new ParsedUpdateContextBuffer(extractPaths(body, INCLUDE_PATTERN), extractPaths(body, EXCLUDE_PATTERN));
    }

    /**
     * 保留响应中的原始 path 文本，后续统一交给路径归一化层处理。
     */
    private List<String> extractPaths(String body, Pattern pattern) {
        Matcher matcher = pattern.matcher(body);
        java.util.ArrayList<String> paths = new java.util.ArrayList<>();
        while (matcher.find()) {
            paths.add(matcher.group(1));
        }
        return List.copyOf(paths);
    }

    public record ParsedUpdateContextBuffer(List<String> includePaths, List<String> excludePaths) {
    }
}
