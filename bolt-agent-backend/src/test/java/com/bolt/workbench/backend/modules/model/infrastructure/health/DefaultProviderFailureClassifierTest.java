package com.bolt.workbench.backend.modules.model.infrastructure.health;

import static org.assertj.core.api.Assertions.assertThat;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory;
import java.net.SocketTimeoutException;
import org.junit.jupiter.api.Test;

class DefaultProviderFailureClassifierTest {

    private final DefaultProviderFailureClassifier classifier = new DefaultProviderFailureClassifier();

    @Test
    void shouldClassifyCommonProviderFailures() {
        assertThat(classifier.classify(new BizException(ErrorCodes.CREDENTIAL_INVALID, "bad key")))
                .isEqualTo(ProviderFailureCategory.AUTH_FAILED);
        assertThat(classifier.classify(new SocketTimeoutException("read timed out")))
                .isEqualTo(ProviderFailureCategory.TIMEOUT);
        assertThat(classifier.classify(new IllegalStateException("HTTP 503 upstream unavailable")))
                .isEqualTo(ProviderFailureCategory.PROVIDER_5XX);
        assertThat(classifier.classify(new BizException(ErrorCodes.INVALID_MODEL, "Model not found")))
                .isEqualTo(ProviderFailureCategory.MODEL_NOT_FOUND);
        assertThat(classifier.classify(new RuntimeException("unmapped failure")))
                .isEqualTo(ProviderFailureCategory.UNKNOWN);
    }

    @Test
    void shouldClassifyCredentialAndCapabilityFailures() {
        assertThat(classifier.classify(new BizException(ErrorCodes.CREDENTIAL_NOT_FOUND, "missing credential")))
                .isEqualTo(ProviderFailureCategory.CREDENTIAL_MISSING);
        assertThat(classifier.classify(new BizException(ErrorCodes.INVALID_REQUEST, "streaming capability unsupported")))
                .isEqualTo(ProviderFailureCategory.UNSUPPORTED_CAPABILITY);
        assertThat(classifier.classify(new IllegalArgumentException("context length exceeded")))
                .isEqualTo(ProviderFailureCategory.CONTEXT_LENGTH_EXCEEDED);
        assertThat(classifier.classify(new IllegalStateException("429 rate limit")))
                .isEqualTo(ProviderFailureCategory.RATE_LIMITED);
    }
}
