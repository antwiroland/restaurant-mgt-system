package com.restaurantmanager.core.common;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Customer-facing secret codes (reservation management codes, order tracking codes).
 *
 * <ul>
 *   <li>Alphabet: Crockford base32 (no I, L, O, U), so codes read well aloud and over SMS.</li>
 *   <li>Generated with {@link SecureRandom}; 5 bits of entropy per character.</li>
 *   <li>Case-insensitive: input is upper-cased, separators dropped and look-alikes (O→0, I/L→1) folded.</li>
 *   <li>Stored as a keyed HMAC for lookup (a leaked table does not reveal codes) and, where the owner must be
 *       able to see the code again, AES-GCM encrypted.</li>
 * </ul>
 */
public final class SecureCodes {
    public static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;

    private final byte[] macKey;
    private final SecretKeySpec aesKey;
    /** Keys derived from earlier secrets: still accepted for lookups, decryption and tokens, never used to write. */
    private final java.util.List<SecureCodes> previous;

    /** {@code secret}: the codes secret; separate keys are derived for hashing and encryption. */
    public SecureCodes(String secret) {
        this(secret, java.util.List.of());
    }

    /**
     * {@code previousSecrets}: secrets used before a rotation. Codes stored under them keep working (and are re-stored
     * under the current secret when looked up); new codes and tokens always use {@code secret}.
     */
    public SecureCodes(String secret, java.util.List<String> previousSecrets) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("A codes secret is required");
        }
        this.macKey = sha256("codes-hmac:" + secret);
        this.aesKey = new SecretKeySpec(sha256("codes-aes:" + secret), "AES");
        this.previous = previousSecrets.stream()
                .filter(old -> old != null && !old.isBlank() && !old.equals(secret))
                .distinct()
                .map(SecureCodes::new)
                .toList();
    }

    /** The hash under the current secret first, then under each previous secret (for lookups during a rotation). */
    public java.util.List<String> candidateHashes(String canonicalCode) {
        java.util.List<String> hashes = new java.util.ArrayList<>();
        hashes.add(hash(canonicalCode));
        previous.forEach(old -> hashes.add(old.hash(canonicalCode)));
        return hashes;
    }

    /** Constant-time check of a hash made by {@link #hash} under the current or a previous secret. */
    public boolean verify(String value, String givenHash) {
        if (givenHash == null) {
            return false;
        }
        byte[] given = givenHash.getBytes(StandardCharsets.UTF_8);
        boolean ok = false;
        for (String candidate : candidateHashes(value)) {
            ok |= MessageDigest.isEqual(candidate.getBytes(StandardCharsets.UTF_8), given);
        }
        return ok;
    }

    /** Random characters from {@link #ALPHABET}. */
    public static String random(int length) {
        StringBuilder out = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            out.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return out.toString();
    }

    /** "ABCDEFGHJK" -> "ABCDE-FGHJK" (groups of {@code size}). */
    public static String group(String raw, int size) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            if (i > 0 && i % size == 0) {
                out.append('-');
            }
            out.append(raw.charAt(i));
        }
        return out.toString();
    }

    /**
     * Canonical body of a code typed by a person: strips {@code prefix} (e.g. "RSV"), separators and spaces,
     * upper-cases and folds look-alikes. Empty when the result is not exactly {@code length} valid characters.
     */
    public static Optional<String> canonical(String input, String prefix, int length) {
        if (input == null) {
            return Optional.empty();
        }
        String value = input.toUpperCase().replaceAll("[^0-9A-Z]", "");
        if (prefix != null && value.length() == length + prefix.length() && value.startsWith(prefix)) {
            value = value.substring(prefix.length());
        }
        value = value.replace('O', '0').replace('I', '1').replace('L', '1');
        if (value.length() != length) {
            return Optional.empty();
        }
        for (int i = 0; i < value.length(); i++) {
            if (ALPHABET.indexOf(value.charAt(i)) < 0) {
                return Optional.empty();
            }
        }
        return Optional.of(value);
    }

    /** Deterministic keyed hash of a canonical code, hex, 64 chars. */
    public String hash(String canonicalCode) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(macKey, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(canonicalCode.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC unavailable", ex);
        }
    }

    public String encrypt(String plain) {
        try {
            byte[] iv = new byte[GCM_IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, aesKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] sealed = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + sealed.length).put(iv).put(sealed).array());
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Encryption unavailable", ex);
        }
    }

    /** Empty when the value is missing or cannot be decrypted with the current or a previous secret. */
    public Optional<String> decrypt(String sealedBase64) {
        Optional<String> plain = decryptWithThisKey(sealedBase64);
        for (int i = 0; plain.isEmpty() && i < previous.size(); i++) {
            plain = previous.get(i).decryptWithThisKey(sealedBase64);
        }
        return plain;
    }

    private Optional<String> decryptWithThisKey(String sealedBase64) {
        if (sealedBase64 == null || sealedBase64.isBlank()) {
            return Optional.empty();
        }
        try {
            byte[] all = Base64.getDecoder().decode(sealedBase64);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, aesKey, new GCMParameterSpec(GCM_TAG_BITS, all, 0, GCM_IV_BYTES));
            byte[] plain = cipher.doFinal(all, GCM_IV_BYTES, all.length - GCM_IV_BYTES);
            return Optional.of(new String(plain, StandardCharsets.UTF_8));
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
