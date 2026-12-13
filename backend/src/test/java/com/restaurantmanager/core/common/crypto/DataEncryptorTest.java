package com.restaurantmanager.core.common.crypto;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DataEncryptorTest {
    @TempDir
    Path dir;

    private static String newKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    @Test
    void givenValue_whenEncrypted_thenRoundTripsWithRandomIv() {
        DataEncryptor enc = new DataEncryptor(newKey(), "", dir.resolve("unused.key").toString());
        String a = enc.encrypt("1234567890123");
        String b = enc.encrypt("1234567890123");
        assertThat(a).startsWith("enc:v1:").doesNotContain("1234567890123").isNotEqualTo(b);
        assertThat(enc.decrypt(a)).isEqualTo("1234567890123");
        assertThat(enc.encrypt(null)).isNull();
        assertThat(enc.encrypt(a)).isEqualTo(a); // never double-encrypted
    }

    @Test
    void givenLegacyPlainText_whenRead_thenReturnedAsIs_andFlaggedForEncryption() {
        DataEncryptor enc = new DataEncryptor(newKey(), "", dir.resolve("unused.key").toString());
        assertThat(enc.decrypt("0244000001")).isEqualTo("0244000001");
        assertThat(enc.needsReEncryption("0244000001")).isTrue();
        assertThat(enc.needsReEncryption(enc.encrypt("x"))).isFalse();
    }

    @Test
    void givenRotatedKey_whenReadingOldValue_thenPreviousKeyDecryptsIt_andWithoutItFailsLoudly() {
        String oldKey = newKey();
        String stored = new DataEncryptor(oldKey, "", dir.resolve("a.key").toString()).encrypt("secret");
        DataEncryptor rotated = new DataEncryptor(newKey(), oldKey, dir.resolve("b.key").toString());
        assertThat(rotated.decrypt(stored)).isEqualTo("secret");
        assertThat(rotated.needsReEncryption(stored)).isTrue();
        DataEncryptor wrong = new DataEncryptor(newKey(), "", dir.resolve("c.key").toString());
        assertThatThrownBy(() -> wrong.decrypt(stored)).isInstanceOf(IllegalStateException.class).hasMessageContaining("not configured");
    }

    @Test
    void givenTamperedValue_whenDecrypted_thenRejected() {
        DataEncryptor enc = new DataEncryptor(newKey(), "", dir.resolve("unused.key").toString());
        String stored = enc.encrypt("secret");
        String tampered = stored.substring(0, stored.length() - 3) + (stored.endsWith("A") ? "BBB" : "AAA");
        assertThatThrownBy(() -> enc.decrypt(tampered)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void givenNoKey_whenStarting_thenKeyFileGeneratedOnceAndReused() throws Exception {
        Path file = dir.resolve("keys/data.key");
        DataEncryptor first = new DataEncryptor("", "", file.toString());
        assertThat(first.keyGeneratedThisStart()).isTrue();
        assertThat(Files.exists(file)).isTrue();
        String stored = first.encrypt("abc");
        DataEncryptor second = new DataEncryptor("", "", file.toString());
        assertThat(second.keyGeneratedThisStart()).isFalse();
        assertThat(second.decrypt(stored)).isEqualTo("abc");
        assertThat(second.fingerprint("x")).isEqualTo(first.fingerprint("x"));
    }

    @Test
    void givenBadKey_whenStarting_thenRefuses() {
        assertThatThrownBy(() -> new DataEncryptor("not-base64!", "", dir.resolve("x.key").toString())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new DataEncryptor(Base64.getEncoder().encodeToString(new byte[16]), "", dir.resolve("x.key").toString()))
                .hasMessageContaining("32 bytes");
    }
}
