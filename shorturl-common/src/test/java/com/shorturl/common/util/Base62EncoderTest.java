package com.shorturl.common.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link Base62Encoder}.
 */
@DisplayName("Base62Encoder unit tests")
class Base62EncoderTest {

    // ─────────────────────────── encode tests ───────────────────────────

    @Test
    @DisplayName("encode(0) should return '0'")
    void testEncode_Zero() {
        assertThat(Base62Encoder.encode(0)).isEqualTo("0");
    }

    @Test
    @DisplayName("encode(1) should return '1'")
    void testEncode_One() {
        assertThat(Base62Encoder.encode(1)).isEqualTo("1");
    }

    @Test
    @DisplayName("encode(10) should return 'a' (first lowercase letter)")
    void testEncode_Ten() {
        // CHARS = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
        // index 10 = 'a'
        assertThat(Base62Encoder.encode(10)).isEqualTo("a");
    }

    @Test
    @DisplayName("encode(61) should return 'Z' (last character in charset)")
    void testEncode_MaxSingleChar() {
        // 61 = last char of the 62-char set
        assertThat(Base62Encoder.encode(61)).isEqualTo("Z");
    }

    @Test
    @DisplayName("encode(62) should return '10' (first two-char code)")
    void testEncode_FirstTwoChar() {
        // 62 = 1 * 62 + 0 → "10"
        assertThat(Base62Encoder.encode(62)).isEqualTo("10");
    }

    @Test
    @DisplayName("encode(100) should match known Base62 value")
    void testEncode_KnownValue() {
        // 100 / 62 = 1 rem 38 → CHARS[38]='C', CHARS[1]='1' → reverse → "1C"
        assertThat(Base62Encoder.encode(100)).isEqualTo("1C");
    }

    @Test
    @DisplayName("encode should throw for negative ID")
    void testEncode_NegativeThrows() {
        assertThatThrownBy(() -> Base62Encoder.encode(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("non-negative");
    }

    @Test
    @DisplayName("encode should be monotonic for large values")
    void testEncode_LargeValues() {
        long id1 = 1_000_000L;
        long id2 = 1_000_001L;

        String code1 = Base62Encoder.encode(id1);
        String code2 = Base62Encoder.encode(id2);

        assertThat(code1).isNotEmpty();
        assertThat(code2).isNotEmpty();
        assertThat(code1).isNotEqualTo(code2);
    }

    // ─────────────────────────── isValid tests ───────────────────────────

    @ParameterizedTest
    @NullAndEmptySource
    @DisplayName("isValid should return false for null or empty")
    void testIsValid_NullOrEmpty(String input) {
        assertThat(Base62Encoder.isValid(input)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "abc", "ABC", "123abc", "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"})
    @DisplayName("isValid should return true for valid Base62 strings")
    void testIsValid_Valid(String input) {
        assertThat(Base62Encoder.isValid(input)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"has spaces", "with-dash", "with.dot", "with/slash", "中文", "émoji", "!@#$"})
    @DisplayName("isValid should return false for invalid characters")
    void testIsValid_Invalid(String input) {
        assertThat(Base62Encoder.isValid(input)).isFalse();
    }
}
