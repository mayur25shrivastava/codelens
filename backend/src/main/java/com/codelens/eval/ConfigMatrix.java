package com.codelens.eval;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds the list of configurations from the matrix file: a baseline, one-factor-at-a-time variations of it, and a few
 * hand-written combinations (docs/EVAL_PLAN.md section 4). Each entry overlays only the keys it names on the baseline.
 */
public final class ConfigMatrix {

    private static final Set<String> KEYS = Set.of("name", "chunker", "header", "search", "rerank", "rewrite", "k", "merge");
    private static final Set<String> SEARCH = Set.of("vector", "keyword", "hybrid");
    private static final Set<String> CHUNKERS = Set.of(EvalConfig.CHUNKER_LINE, EvalConfig.CHUNKER_AST);

    private ConfigMatrix() {}

    public static List<EvalConfig> parse(Object root) {
        if (!(root instanceof Map<?, ?> top) || !(top.get("baseline") instanceof Map<?, ?> baseline)) {
            throw new IllegalArgumentException("The matrix file needs a 'baseline' mapping.");
        }
        List<String> errors = new ArrayList<>();
        Map<String, Object> base = asMap(baseline, "baseline", errors);
        base.putIfAbsent("name", "baseline");
        List<EvalConfig> out = new ArrayList<>();
        Set<String> names = new HashSet<>();
        add(out, names, base, Map.of(), "baseline", errors);
        for (String section : List.of("variations", "combos")) {
            Object raw = top.get(section);
            if (raw == null) {
                continue;
            }
            if (!(raw instanceof List<?> list)) {
                errors.add(section + " must be a list");
                continue;
            }
            for (int i = 0; i < list.size(); i++) {
                String where = section + " #" + (i + 1);
                if (!(list.get(i) instanceof Map<?, ?> m)) {
                    errors.add(where + ": not a mapping");
                    continue;
                }
                add(out, names, base, asMap(m, where, errors), where, errors);
            }
        }
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException("Invalid matrix file:\n  - " + String.join("\n  - ", errors));
        }
        return List.copyOf(out);
    }

    private static Map<String, Object> asMap(Map<?, ?> m, String where, List<String> errors) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : m.entrySet()) {
            String key = String.valueOf(e.getKey());
            if (!KEYS.contains(key)) {
                errors.add(where + ": unknown key '" + key + "'");
            }
            out.put(key, e.getValue());
        }
        return out;
    }

    private static void add(List<EvalConfig> out, Set<String> names, Map<String, Object> base, Map<String, Object> over,
                            String where, List<String> errors) {
        Map<String, Object> m = new LinkedHashMap<>(base);
        m.putAll(over);
        try {
            String name = str(m, "name", null);
            if (name == null || name.isBlank()) {
                errors.add(where + ": name is missing");
                return;
            }
            if (!names.add(name)) {
                errors.add(where + ": duplicate name '" + name + "'");
            }
            String chunker = str(m, "chunker", EvalConfig.CHUNKER_LINE);
            String search = str(m, "search", "vector");
            if (!CHUNKERS.contains(chunker)) {
                errors.add(where + ": chunker must be line or java-ast");
            }
            if (!SEARCH.contains(search)) {
                errors.add(where + ": search must be vector, keyword or hybrid");
            }
            int k = m.get("k") instanceof Number n ? n.intValue() : 8;
            if (k < 1 || k > 50) {
                errors.add(where + ": k must be between 1 and 50");
            }
            out.add(new EvalConfig(name, chunker, bool(m, "header", true), search, bool(m, "rerank", false),
                    bool(m, "rewrite", false), k, bool(m, "merge", false)));
        } catch (IllegalArgumentException e) {
            errors.add(where + ": " + e.getMessage());
        }
    }

    private static String str(Map<String, Object> m, String key, String dflt) {
        Object v = m.get(key);
        return v == null ? dflt : String.valueOf(v);
    }

    private static boolean bool(Map<String, Object> m, String key, boolean dflt) {
        Object v = m.get(key);
        if (v == null) {
            return dflt;
        }
        if (v instanceof Boolean b) {
            return b;
        }
        throw new IllegalArgumentException(key + " must be true or false");
    }
}
