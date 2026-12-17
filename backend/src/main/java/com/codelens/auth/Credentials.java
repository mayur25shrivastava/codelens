package com.codelens.auth;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

/** Input rules for registration and login. Pure functions, no Spring. */
public final class Credentials {

    public static final int MIN_PASSWORD_CHARS = 10;
    /** BCrypt only reads the first 72 bytes; longer passwords would be silently truncated, so they are refused. */
    public static final int MAX_PASSWORD_BYTES = 72;
    private static final int MAX_EMAIL_CHARS = 254;
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private Credentials() {}

    /** Trimmed, lower-cased address, or null if it does not look like an email address. */
    public static String normalizeEmail(String raw) {
        if (raw == null) {
            return null;
        }
        String e = raw.strip().toLowerCase(Locale.ROOT);
        return e.length() <= MAX_EMAIL_CHARS && EMAIL.matcher(e).matches() ? e : null;
    }

    /** Null when the password is acceptable, otherwise a message safe to show the user. */
    public static String passwordProblem(String password, String normalizedEmail) {
        if (password == null || password.length() < MIN_PASSWORD_CHARS) {
            return "The password must be at least " + MIN_PASSWORD_CHARS + " characters.";
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            return "The password must be at most " + MAX_PASSWORD_BYTES + " bytes.";
        }
        if (password.strip().isEmpty() || password.toLowerCase(Locale.ROOT).equals(normalizedEmail)) {
            return "Choose a password that is not blank and not your email address.";
        }
        return null;
    }
}
