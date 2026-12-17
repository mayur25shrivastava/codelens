package com.codelens.ratelimit;

import java.util.regex.Pattern;

/** Which rate-limit bucket a request falls into. Pure function of method and path. */
public enum RequestCategory {
    ASK, WRITE, READ, NONE;

    private static final Pattern ASK_PATH = Pattern.compile("^/api/conversations/[^/]+/messages/?$");

    public static RequestCategory of(String method, String path) {
        if (path == null || !path.startsWith("/api/") || path.equals("/api/health") || path.startsWith("/api/auth/")) {
            return NONE;
        }
        if ("POST".equals(method) && ASK_PATH.matcher(path).matches()) {
            return ASK;
        }
        return switch (method) {
            case "GET", "HEAD", "OPTIONS" -> READ;
            default -> WRITE;
        };
    }
}
