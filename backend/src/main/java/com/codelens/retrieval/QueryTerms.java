package com.codelens.retrieval;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a natural-language question into keyword terms for Postgres full-text search. Every term is lowercase
 * letters and digits only, so the result can be joined with " | " and passed to to_tsquery without any chance of a
 * syntax error or injection. Identifier-looking words (camelCase, snake_case, dotted names) come first and are also
 * split into parts, because the question may say "add pet" while the code says addPet.
 */
public final class QueryTerms {

    static final int MAX_TERMS = 12;
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}_.]+");
    private static final Pattern CAMEL = Pattern.compile("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])");
    private static final Set<String> STOP = Set.of("the", "a", "an", "is", "are", "was", "were", "be", "to", "of",
            "in", "on", "at", "for", "and", "or", "it", "its", "this", "that", "these", "those", "how", "what",
            "where", "when", "why", "which", "who", "does", "do", "did", "can", "could", "should", "would", "with",
            "from", "by", "as", "about", "into", "me", "my", "i", "we", "you", "there", "any", "all", "use", "used",
            "code", "file", "files", "work", "works", "show", "tell", "explain");

    private QueryTerms() {}

    public static List<String> extract(String question) {
        if (question == null || question.isBlank()) {
            return List.of();
        }
        Set<String> identifiers = new LinkedHashSet<>();
        Set<String> parts = new LinkedHashSet<>();
        Set<String> plain = new LinkedHashSet<>();
        Matcher m = WORD.matcher(question);
        while (m.find()) {
            String word = trimPunctuation(m.group());
            if (word.isEmpty()) {
                continue;
            }
            boolean identifier = word.matches(".*[a-z][A-Z].*") || word.contains("_") || word.contains(".");
            for (String piece : word.split("[._]+")) {
                String lower = clean(piece);
                if (usable(lower)) {
                    (identifier ? identifiers : plain).add(lower);
                }
                if (piece.matches(".*[a-z0-9][A-Z].*")) {
                    for (String sub : CAMEL.split(piece)) {
                        String s = clean(sub);
                        if (usable(s) && s.length() >= 3) {
                            parts.add(s);
                        }
                    }
                }
            }
        }
        List<String> out = new ArrayList<>();
        for (Set<String> group : List.of(identifiers, plain, parts)) {
            for (String t : group) {
                if (out.size() < MAX_TERMS && !out.contains(t)) {
                    out.add(t);
                }
            }
        }
        return List.copyOf(out);
    }

    /** "a | b | c" for to_tsquery, or null when there is nothing to search for. */
    public static String toTsQuery(String question) {
        List<String> terms = extract(question);
        return terms.isEmpty() ? null : String.join(" | ", terms);
    }

    private static String trimPunctuation(String s) {
        int a = 0;
        int b = s.length();
        while (a < b && (s.charAt(a) == '.' || s.charAt(a) == '_')) {
            a++;
        }
        while (b > a && (s.charAt(b - 1) == '.' || s.charAt(b - 1) == '_')) {
            b--;
        }
        return s.substring(a, b);
    }

    private static String clean(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static boolean usable(String t) {
        return t.length() >= 2 && !STOP.contains(t);
    }
}
