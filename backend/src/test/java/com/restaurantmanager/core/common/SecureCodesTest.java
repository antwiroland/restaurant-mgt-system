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

    @org.junit.jupiter.api.Test
    void codesStoredUnderAPreviousSecretStillWorkAfterRotation() {
        SecureCodes before = new SecureCodes("old-secret");
        String code = "ABCDE12345";
        String storedHash = before.hash(code);
        String sealed = before.encrypt(code);
        String token = before.hash("track-access:payload");

        SecureCodes after = new SecureCodes("new-secret", java.util.List.of("old-secret"));
        org.assertj.core.api.Assertions.assertThat(after.hash(code)).isNotEqualTo(storedHash);
        org.assertj.core.api.Assertions.assertThat(after.candidateHashes(code)).containsExactly(after.hash(code), storedHash);
        org.assertj.core.api.Assertions.assertThat(after.decrypt(sealed)).contains(code);
        org.assertj.core.api.Assertions.assertThat(after.verify("track-access:payload", token)).isTrue();
        org.assertj.core.api.Assertions.assertThat(after.verify("track-access:payload", "nope")).isFalse();

        SecureCodes unrelated = new SecureCodes("new-secret");
        org.assertj.core.api.Assertions.assertThat(unrelated.decrypt(sealed)).isEmpty();
        org.assertj.core.api.Assertions.assertThat(unrelated.verify("track-access:payload", token)).isFalse();
    }
}
