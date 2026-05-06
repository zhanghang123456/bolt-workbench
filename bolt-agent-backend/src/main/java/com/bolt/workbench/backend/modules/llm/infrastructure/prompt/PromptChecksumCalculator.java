package com.bolt.workbench.backend.modules.llm.infrastructure.prompt;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.stereotype.Component;

/**
 * Prompt 内容 hash 计算器，固定使用 SHA-256。
 */
@Component
public class PromptChecksumCalculator {

    public String sha256(String content) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256")
                    .digest((content == null ? "" : content).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 not available", exception);
        }
    }
}
