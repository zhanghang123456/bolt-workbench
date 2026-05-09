package com.bolt.workbench.backend.common.exception;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BizGuardsTest {

    @Test
    void requireNonNullReturnsValue() {
        Object value = new Object();

        assertThat(BizGuards.requireNonNull(value, "value is required")).isSameAs(value);
    }

    @Test
    void requireNonNullThrowsInvalidRequestException() {
        assertThatThrownBy(() -> BizGuards.requireNonNull(null, "value is required"))
                .isInstanceOfSatisfying(InvalidRequestException.class, exception -> {
                    assertThat(exception.getCode()).isEqualTo(ErrorCodes.INVALID_REQUEST);
                    assertThat(exception.getMessage()).isEqualTo("value is required");
                });
    }

    @Test
    void requireTextReturnsText() {
        assertThat(BizGuards.requireText("hello", "text is required")).isEqualTo("hello");
    }

    @Test
    void requireTextThrowsForBlankText() {
        assertThatThrownBy(() -> BizGuards.requireText(" ", "text is required"))
                .isInstanceOfSatisfying(InvalidRequestException.class, exception -> {
                    assertThat(exception.getCode()).isEqualTo(ErrorCodes.INVALID_REQUEST);
                    assertThat(exception.getMessage()).isEqualTo("text is required");
                });
    }

    @Test
    void detailsAllowsNullValues() {
        Map<String, Object> details = BizGuards.details("field", null, "message", "invalid");

        assertThat(details).containsEntry("field", null)
                .containsEntry("message", "invalid");
    }

    @Test
    void detailsRejectsInvalidKeysAndPairs() {
        assertThatThrownBy(() -> BizGuards.details(null, "value"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("details key must not be blank");
        assertThatThrownBy(() -> BizGuards.details("field", "value", "message"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("details requires key-value pairs");
        assertThatThrownBy(() -> BizGuards.details("field", "value", 1, "message"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("details key must be a String");
    }
}
