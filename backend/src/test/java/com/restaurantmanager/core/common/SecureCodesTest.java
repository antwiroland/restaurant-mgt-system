package com.restaurantmanager.core.common;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class SecureCodesTest {
    private final SecureCodes codes = new SecureCodes("test-secret");

    @Test
    void randomCodesUseTheUnambiguousAlphabetAndDoNotRepeat() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            String code = SecureCodes.random(10);
            assertThat(code).hasSize(10).matches("[0-9A-HJKMNP-TV-Z]{10}");
            seen.add(code);
        }
        assertThat(seen).hasSize(10_000);
    }

    @Test
    void canonicalIsCaseInsensitiveAndForgivesSeparatorsPrefixAndLookAlikes() {
        assertThat(SecureCodes.canonical("rsv-abcde-fghjk", "RSV", 10)).contains("ABCDEFGHJK");
        assertThat(SecureCodes.canonical(" abcde fghjk ", "RSV", 10)).contains("ABCDEFGHJK");
        assertThat(SecureCodes.canonical("ABCDO-FGHJI", "RSV", 10)).contains("ABCD0FGHJ1");
        assertThat(SecureCodes.canonical("abcdl-fghjk", null, 10)).contains("ABCD1FGHJK");
    }

    @Test
    void canonicalRejectsWrongLengthOrCharacters() {
        assertThat(SecureCodes.canonical("ABCDE", "RSV", 10)).isEmpty();
        assertThat(SecureCodes.canonical("ABCDE-FGHJKZ", "RSV", 10)).isEmpty();
        assertThat(SecureCodes.canonical("ABCDE-FGHJU", "RSV", 10)).isEmpty(); // U is not in the alphabet
        assertThat(SecureCodes.canonical(null, "RSV", 10)).isEmpty();
    }

    @Test
    void hashIsDeterministicKeyedAndDoesNotContainTheCode() {
        String hash = codes.hash("ABCDEFGHJK");
        assertThat(hash).hasSize(64).isEqualTo(codes.hash("ABCDEFGHJK")).doesNotContain("ABCDEFGHJK");
        assertThat(new SecureCodes("other-secret").hash("ABCDEFGHJK")).isNotEqualTo(hash);
    }

    @Test
    void encryptRoundTripsAndFailsClosedUnderAnotherKey() {
        String sealed = codes.encrypt("ABCDEFGHJK");
        assertThat(sealed).doesNotContain("ABCDEFGHJK").isNotEqualTo(codes.encrypt("ABCDEFGHJK"));
        assertThat(codes.decrypt(sealed)).contains("ABCDEFGHJK");
        assertThat(new SecureCodes("other-secret").decrypt(sealed)).isEmpty();
        assertThat(codes.decrypt("not-base64!")).isEmpty();
    }

    @Test
    void groupFormatsForReading() {
        assertThat(SecureCodes.group("ABCDEFGHJK", 5)).isEqualTo("ABCDE-FGHJK");
    }
}
