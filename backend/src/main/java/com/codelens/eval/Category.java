package com.codelens.eval;

/** Question kinds from docs/EVAL_PLAN.md. YAML spelling uses a hyphen for MULTI_FILE ("multi-file"). */
public enum Category {
    LOCATE, EXPLAIN, MULTI_FILE, IDENTIFIER, NEGATIVE, FOLLOWUP;

    public static Category parse(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("category is missing");
        }
        try {
            return valueOf(raw.strip().toUpperCase(java.util.Locale.ROOT).replace('-', '_'));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("unknown category '" + raw + "' (use locate, explain, multi-file, identifier, negative or followup)");
        }
    }

    public String label() {
        return name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
    }
}
