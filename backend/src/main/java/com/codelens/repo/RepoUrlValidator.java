package com.codelens.repo;

import com.codelens.common.error.InvalidRepoUrlException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Strict allowlist validation of repository URLs (docs/SECURITY.md T2).
 *
 * <p>Rather than parsing a URL and then checking pieces (where parser quirks can be exploited),
 * the whole string must match one narrow pattern: https, host exactly github.com, no userinfo,
 * no port, no query/fragment, no encoded characters, path exactly /owner/repo[.git][/].
 */
public final class RepoUrlValidator {

    private static final int MAX_LENGTH = 300;

    // GitHub owner: alphanumerics and hyphens, max 39. Repo: alphanumerics, '.', '_', '-', max 100.
    private static final Pattern URL = Pattern.compile(
            "^https://github\\.com/([A-Za-z0-9][A-Za-z0-9-]{0,38})/([A-Za-z0-9._-]{1,100})/?$",
            Pattern.CASE_INSENSITIVE);

    private RepoUrlValidator() {}

    public static NormalizedRepoUrl validate(String raw) {
        if (raw == null || raw.isBlank()) {
            throw invalid();
        }
        String input = raw.trim();
        if (input.length() > MAX_LENGTH) {
            throw invalid();
        }
        Matcher m = URL.matcher(input);
        if (!m.matches()) {
            throw invalid();
        }
        String owner = m.group(1).toLowerCase(Locale.ROOT);
        String name = m.group(2).toLowerCase(Locale.ROOT);
        if (name.endsWith(".git")) {
            name = name.substring(0, name.length() - 4);
        }
        // Reject empty / dot-only names ("." , ".."), and names that still end in ".git" (GitHub forbids them).
        if (name.isEmpty() || name.chars().allMatch(c -> c == '.') || name.endsWith(".git")) {
            throw invalid();
        }
        return new NormalizedRepoUrl(owner, name);
    }

    private static InvalidRepoUrlException invalid() {
        return new InvalidRepoUrlException("Only public github.com repositories (https://github.com/<owner>/<repo>) are supported.");
    }
}
