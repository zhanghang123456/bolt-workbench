package com.bolt.workbench.backend.modules.llm.application.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptBinding;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import org.springframework.util.StringUtils;

/**
 * Prompt 灰度策略：同一 conversationId/runId 稳定命中同一百分比分桶。
 */
public class PromptRolloutPolicy {

    public boolean matches(PromptBinding binding, PromptResolutionCommand command) {
        int rollout = binding.getRolloutPercentage() == null ? 100 : binding.getRolloutPercentage();
        if (rollout >= 100) {
            return true;
        }
        if (rollout <= 0) {
            return false;
        }
        String seed = StringUtils.hasText(command.conversationId()) ? command.conversationId() : command.runId();
        if (!StringUtils.hasText(seed)) {
            return false;
        }
        return bucket(seed) < rollout;
    }

    int bucket(String seed) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(seed.getBytes(StandardCharsets.UTF_8));
            int value = ((hash[0] & 0xff) << 24)
                    | ((hash[1] & 0xff) << 16)
                    | ((hash[2] & 0xff) << 8)
                    | (hash[3] & 0xff);
            return Math.floorMod(value, 100);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 not available", exception);
        }
    }
}
