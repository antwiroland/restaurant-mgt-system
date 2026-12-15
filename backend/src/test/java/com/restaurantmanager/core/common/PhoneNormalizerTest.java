package com.restaurantmanager.core.common;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PhoneNormalizerTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "0244123456", "024 412 3456", "024-412-3456", "244123456", "233244123456",
            "+233244123456", "+233 24 412 3456", "00233244123456", "+2330244123456", "(024) 412.3456"
    })
    void ghanaianFormsBecomeE164(String raw) {
        assertThat(PhoneNormalizer.toE164(raw)).isEqualTo("+233244123456");
    }

    @Test
    void ghanaFixedLineAndOtherMobilePrefixesAreAccepted() {
        assertThat(PhoneNormalizer.toE164("0302123456")).isEqualTo("+233302123456");
        assertThat(PhoneNormalizer.toE164("0554123456")).isEqualTo("+233554123456");
    }

    @Test
    void internationalNumbersAreKept() {
        assertThat(PhoneNormalizer.toE164("+44 7911 123456")).isEqualTo("+447911123456");
        assertThat(PhoneNormalizer.toE164("0044 7911 123456")).isEqualTo("+447911123456");
    }

    @ParameterizedTest
    @ValueSource(strings = {"12345", "0144123456", "+233144123456", "abc", "+23324412345", "02441234567", "+0123456789"})
    void invalidNumbersAreRejected(String raw) {
        assertThat(PhoneNormalizer.tryNormalize(raw)).isEmpty();
        assertThatThrownBy(() -> PhoneNormalizer.toE164(raw))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Invalid phone number");
    }

    @Test
    void blankIsRequired() {
        assertThatThrownBy(() -> PhoneNormalizer.toE164("  ")).hasMessageContaining("required");
    }

    @Test
    void canonicalKeepsUnrecognisedValuesInsteadOfFailing() {
        assertThat(PhoneNormalizer.canonical("0244123456")).isEqualTo("+233244123456");
        assertThat(PhoneNormalizer.canonical(" 12345 ")).isEqualTo("12345");
    }

    @Test
    void sameNumberComparesNormalisedForms() {
        assertThat(PhoneNormalizer.sameNumber("0244123456", "+233 24 412 3456")).isTrue();
        assertThat(PhoneNormalizer.sameNumber("0244123456", "0244123457")).isFalse();
        assertThat(PhoneNormalizer.sameNumber("junk", "junk")).isFalse();
    }

    @Test
    void maskShowsOnlyLastFourDigits() {
        assertThat(PhoneNormalizer.mask("+233244123456")).isEqualTo("•••• 3456");
    }
}
