package com.restaurantmanager.core.common.crypto;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Field-level encryption for sensitive data at rest (employee payout account and Mobile Money numbers).
 *
 * <p>AES-256-GCM with a random 96-bit IV per value. Stored form: {@code enc:v1:<keyId>:<base64(iv || ciphertext+tag)>},
 * where keyId is the first 8 hex characters of SHA-256(key), so a value written with an older key is still readable
 * after rotation (put the old key in {@code app.security.previous-data-keys}).
 *
 * <p>The key is never in source code. It comes from {@code DATA_ENCRYPTION_KEY} (base64 of 32 random bytes); if that
 * is not set, from a key file ({@code app.security.data-key-file}) that is generated once with owner-only permissions.
 * Production should set the environment variable (and back it up): values cannot be read without the key.
 */
@Component
public class DataEncryptor {
    private static final Logger log = LoggerFactory.getLogger(DataEncryptor.class);
    static final String PREFIX = "enc:v1:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecureRandom random = new SecureRandom();
    private final byte[] currentKey;
    private final String currentKeyId;
    private final Map<String, byte[]> keys = new LinkedHashMap<>();
    private final boolean generated;
    private final String source;
    private final Path generatedFile;

    public DataEncryptor(@Value("${app.security.data-key:}") String configuredKey,
                         @Value("${app.security.previous-data-keys:}") String previousKeys,
                         @Value("${app.security.data-key-file:./secrets/data-encryption.key}") String keyFile) {
        boolean wasGenerated = false;
        Path createdFile = null;
        String from;
        byte[] key;
        if (configuredKey != null && !configuredKey.isBlank()) {
            key = decodeKey(configuredKey.trim(), "DATA_ENCRYPTION_KEY");
            from = "environment";
        } else {
            Path path = Path.of(keyFile).toAbsolutePath();
            try {
                if (Files.exists(path)) {
                    key = decodeKey(Files.readString(path, StandardCharsets.US_ASCII).trim(), path.toString());
                } else {
                    key = new byte[32];
                    random.nextBytes(key);
                    writeKeyFile(path, Base64.getEncoder().encodeToString(key));
                    wasGenerated = true;
                    createdFile = path;
                    log.warn("No DATA_ENCRYPTION_KEY set: generated a data encryption key at {}. Back this file up, or set "
                            + "DATA_ENCRYPTION_KEY to its contents; encrypted payout details cannot be read without it.", path);
                }
            } catch (IOException e) {
                throw new IllegalStateException("Cannot read or create the data encryption key file " + path
                        + "; set DATA_ENCRYPTION_KEY instead", e);
            }
            from = "key file";
        }
        this.currentKey = key;
        this.currentKeyId = keyId(key);
        this.keys.put(currentKeyId, key);
        if (previousKeys != null && !previousKeys.isBlank()) {
            for (String part : previousKeys.split(",")) {
                if (!part.isBlank()) {
                    byte[] old = decodeKey(part.trim(), "previous data key");
                    keys.putIfAbsent(keyId(old), old);
                }
            }
        }
        this.generated = wasGenerated;
        this.generatedFile = createdFile;
        this.source = from;
        log.info("Data encryption ready (key {} from {}, {} readable key(s))", currentKeyId, from, keys.size());
    }

    public static boolean isEncrypted(String value) {
        return value != null && value.startsWith(PREFIX);
    }

    /** Encrypts with the current key; null and already-encrypted values pass through unchanged. */
    public String encrypt(String plain) {
        if (plain == null || isEncrypted(plain)) return plain;
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(currentKey, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            byte[] sealed = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + sealed.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(sealed, 0, out, iv.length, sealed.length);
            return PREFIX + currentKeyId + ":" + Base64.getEncoder().encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Encryption failed", e);
        }
    }

    /** Decrypts a stored value; values written before encryption was introduced (no prefix) are returned as they are. */
    public String decrypt(String stored) {
        if (stored == null || !isEncrypted(stored)) return stored;
        String rest = stored.substring(PREFIX.length());
        int colon = rest.indexOf(':');
        if (colon <= 0) throw new IllegalStateException("Malformed encrypted value");
        byte[] key = keys.get(rest.substring(0, colon));
        if (key == null) {
            throw new IllegalStateException("Encrypted value uses key " + rest.substring(0, colon)
                    + ", which is not configured (set it in app.security.previous-data-keys)");
        }
        try {
            byte[] in = Base64.getDecoder().decode(rest.substring(colon + 1));
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, in, 0, IV_BYTES));
            return new String(cipher.doFinal(in, IV_BYTES, in.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Could not decrypt a stored value (wrong key or tampered data)", e);
        }
    }

    /** Keyed fingerprint of a value (HMAC-SHA256 with a key derived from the data key): compare without storing it. */
    public String fingerprint(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            byte[] derived = MessageDigest.getInstance("SHA-256").digest(concat(currentKey, "fingerprint".getBytes(StandardCharsets.US_ASCII)));
            mac.init(new SecretKeySpec(derived, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Fingerprint failed", e);
        }
    }

    /** Values written with a key other than the current one (to re-encrypt after a rotation). */
    public boolean needsReEncryption(String stored) {
        return stored != null && (!isEncrypted(stored) || !stored.startsWith(PREFIX + currentKeyId + ":"));
    }

    /** True when the key file was created during this start (so no earlier encrypted data can be readable with it). */
    public boolean keyGeneratedThisStart() {
        return generated;
    }

    /** Whether values written with this key id (the 8 hex characters after "enc:v1:") can be decrypted. */
    public boolean canRead(String keyId) {
        return keys.containsKey(keyId);
    }

    /**
     * Deletes the key file generated during this start. Used when startup is refused because existing data was written
     * with another key: leaving the new file would let the next restart run with a key that cannot read that data.
     */
    public void discardGeneratedKey() {
        if (generatedFile == null) return;
        try {
            Files.deleteIfExists(generatedFile);
        } catch (IOException e) {
            log.error("Could not delete the generated data encryption key file {}; delete it before restarting", generatedFile);
        }
    }

    public String keySource() {
        return source;
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private static byte[] decodeKey(String base64, String where) {
        byte[] key;
        try {
            key = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("The data encryption key in " + where + " is not valid base64");
        }
        if (key.length != 32) {
            throw new IllegalStateException("The data encryption key in " + where + " must be 32 bytes (base64 of 32 random bytes)");
        }
        return key;
    }

    private static String keyId(byte[] key) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key)).substring(0, 8);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void writeKeyFile(Path path, String content) throws IOException {
        if (path.getParent() != null) Files.createDirectories(path.getParent());
        Files.writeString(path, content + "\n", StandardCharsets.US_ASCII);
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException ignored) {
            // Windows: file system ACLs apply instead.
        }
    }
}
