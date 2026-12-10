package com.restaurantmanager.core.common;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Canonical customer phone format: E.164 ("+233244123456").
 *
 * <p>Ghana is the home market, so national forms are read as Ghanaian:
 * "0244123456", "244123456", "233244123456", "00233244123456" and "+233 24 412 3456"
 * all become "+233244123456". Numbers already in international form ("+44…", "0044…")
 * are kept as long as they have 8–15 digits.
 */
public final class PhoneNormalizer {
    public static final String GHANA_CODE = "233";

    private static final Pattern SEPARATORS = Pattern.compile("[\\s().\\-/]");
    private static final Pattern DIGITS = Pattern.compile("[0-9]+");
    /** Ghana national significant number: 9 digits, starting 2 (mobile), 3 (fixed) or 5 (mobile). */
    private static final Pattern GHANA_NSN = Pattern.compile("[235][0-9]{8}");

    private PhoneNormalizer() {
    }

    /** Normalises to E.164 or throws {@code 400 Invalid phone number}. */
    public static String toE164(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ApiException(400, "Phone number is required");
        }
        return tryNormalize(raw).orElseThrow(() -> new ApiException(400, "Invalid phone number"));
    }

    /** Normalises to E.164, or empty when the value is not a recognisable phone number. */
    public static Optional<String> tryNormalize(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String value = SEPARATORS.matcher(raw.trim()).replaceAll("");
        boolean international = false;
        if (value.startsWith("+")) {
            international = true;
            value = value.substring(1);
        } else if (value.startsWith("00")) {
            international = true;
            value = value.substring(2);
        }
        if (value.isEmpty() || !DIGITS.matcher(value).matches()) {
            return Optional.empty();
        }

        if (!international) {
            if (value.length() == 10 && value.startsWith("0") && GHANA_NSN.matcher(value.substring(1)).matches()) {
                return Optional.of("+" + GHANA_CODE + value.substring(1));
            }
            if (GHANA_NSN.matcher(value).matches()) {
                return Optional.of("+" + GHANA_CODE + value);
            }
            if (value.startsWith(GHANA_CODE)) {
                international = true;
            } else {
                return Optional.empty();
            }
        }

        if (value.startsWith(GHANA_CODE)) {
            String nsn = value.substring(GHANA_CODE.length());
            // Tolerate a stray trunk zero: "+2330244123456".
            if (nsn.length() == 10 && nsn.startsWith("0")) {
                nsn = nsn.substring(1);
            }
            return GHANA_NSN.matcher(nsn).matches() ? Optional.of("+" + GHANA_CODE + nsn) : Optional.empty();
        }
        if (value.startsWith("0") || value.length() < 8 || value.length() > 15) {
            return Optional.empty();
        }
        return Optional.of("+" + value);
    }

    /** E.164 when recognisable, otherwise the trimmed input (for legacy/staff data that must not be rejected). */
    public static String canonical(String raw) {
        if (raw == null) {
            return null;
        }
        return tryNormalize(raw).orElse(raw.trim());
    }

    /** True when both values normalise to the same E.164 number. */
    public static boolean sameNumber(String a, String b) {
        Optional<String> left = tryNormalize(a);
        return left.isPresent() && left.equals(tryNormalize(b));
    }

    /** "+233244123456" -> "•••• 3456" for display to people who have not proven ownership. */
    public static String mask(String phone) {
        if (phone == null || phone.length() < 4) {
            return "••••";
        }
        return "•••• " + phone.substring(phone.length() - 4);
    }
}
