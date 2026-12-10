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

    /** {@code secret} is the server secret (JWT secret); separate keys are derived for hashing and encryption. */
    public SecureCodes(String secret) {
        this.macKey = sha256("codes-hmac:" + secret);
        this.aesKey = new SecretKeySpec(sha256("codes-aes:" + secret), "AES");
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

    /** Empty when the value is missing or cannot be decrypted (e.g. the server secret was rotated). */
    public Optional<String> decrypt(String sealedBase64) {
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
