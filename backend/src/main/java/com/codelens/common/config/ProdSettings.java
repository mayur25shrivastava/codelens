package com.codelens.common.config;

import java.util.ArrayList;
import java.util.List;

/** Pure checks for settings that must not be unsafe in production. Kept free of Spring so it is easy to test. */
public final class ProdSettings {

    private ProdSettings() {}

    public static List<String> problems(String authMode, boolean cookieSecure, String dbPassword, String jwtSecret) {
        List<String> out = new ArrayList<>();
        if ("dev".equals(authMode)) {
            out.add("codelens.auth.mode=dev disables login; production must use jwt");
        }
        if (!cookieSecure) {
            out.add("CODELENS_COOKIE_SECURE must be true in production (the refresh cookie must only travel over HTTPS)");
        }
        if (dbPassword == null || dbPassword.length() < 12 || dbPassword.equals("codelens") || dbPassword.equals("change-me")) {
            out.add("DB_PASSWORD is a default or shorter than 12 characters");
        }
        if (jwtSecret == null || jwtSecret.length() < 32) {
            out.add("CODELENS_JWT_SECRET must be at least 32 characters");
        }
        return out;
    }
}
