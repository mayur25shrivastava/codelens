package com.codelens.eval;

import com.codelens.eval.Question.ChatTurn;
import com.codelens.eval.Question.ExpectedFile;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Turns the generic structure a YAML parser produces (a list of maps) into validated Questions. All problems are
 * collected and reported together, so an author fixes the whole file in one pass.
 */
public final class QuestionParser {

    private QuestionParser() {}

    public static List<Question> parse(Object root) {
        List<String> errors = new ArrayList<>();
        List<Question> out = new ArrayList<>();
        if (root == null) {
            return out; // an empty file is a valid, empty set
        }
        if (!(root instanceof List<?> list)) {
            throw new IllegalArgumentException("The question file must be a YAML list of questions.");
        }
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < list.size(); i++) {
            String where = "entry " + (i + 1);
            if (!(list.get(i) instanceof Map<?, ?> m)) {
                errors.add(where + ": not a mapping");
                continue;
            }
            String id = text(m.get("id"));
            if (id != null) {
                where = "'" + id + "'";
            }
            List<String> local = new ArrayList<>();
            if (id == null || id.isBlank()) {
                local.add("id is missing");
            } else if (!ids.add(id)) {
                local.add("duplicate id");
            }
            String question = text(m.get("question"));
            if (question == null || question.isBlank()) {
                local.add("question is missing");
            }
            Category category = null;
            try {
                category = Category.parse(text(m.get("category")));
            } catch (IllegalArgumentException e) {
                local.add(e.getMessage());
            }
            List<ExpectedFile> files = expectedFiles(m.get("expected_files"), local);
            List<String> points = strings(m.get("expected_answer_points"), "expected_answer_points", local);
            List<ChatTurn> history = history(m.get("history"), local);
            boolean verified = m.get("verified") instanceof Boolean b && b;
            if (m.get("verified") != null && !(m.get("verified") instanceof Boolean)) {
                local.add("verified must be true or false");
            }
            if (category == Category.NEGATIVE && !files.isEmpty()) {
                local.add("a negative question must have no expected_files");
            }
            if (category != null && category != Category.NEGATIVE && files.isEmpty()) {
                local.add("expected_files is empty (only negative questions may leave it empty)");
            }
            if (category == Category.FOLLOWUP && history.isEmpty()) {
                local.add("a followup question needs a non-empty history");
            }
            for (String e : local) {
                errors.add(where + ": " + e);
            }
            if (local.isEmpty()) {
                out.add(new Question(id.strip(), question.strip(), category, files, points, history, verified,
                        text(m.get("notes")) == null ? "" : text(m.get("notes"))));
            }
        }
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException("Invalid question file:\n  - " + String.join("\n  - ", errors));
        }
        return List.copyOf(out);
    }

    private static List<ExpectedFile> expectedFiles(Object raw, List<String> errors) {
        List<ExpectedFile> files = new ArrayList<>();
        if (raw == null) {
            return files;
        }
        if (!(raw instanceof List<?> list)) {
            errors.add("expected_files must be a list");
            return files;
        }
        for (Object o : list) {
            if (!(o instanceof Map<?, ?> m) || text(m.get("path")) == null || text(m.get("path")).isBlank()) {
                errors.add("each expected_files entry needs a path");
                continue;
            }
            Integer start = null;
            Integer end = null;
            Object lines = m.get("lines");
            if (lines != null) {
                if (lines instanceof List<?> l && l.size() == 2 && l.get(0) instanceof Number a && l.get(1) instanceof Number b
                        && a.intValue() >= 1 && b.intValue() >= a.intValue()) {
                    start = a.intValue();
                    end = b.intValue();
                } else {
                    errors.add("lines for " + text(m.get("path")) + " must be [start, end] with 1 <= start <= end");
                }
            }
            files.add(new ExpectedFile(Scorer.normalizePath(text(m.get("path"))), start, end));
        }
        return files;
    }

    private static List<String> strings(Object raw, String field, List<String> errors) {
        List<String> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof List<?> list)) {
            errors.add(field + " must be a list");
            return out;
        }
        for (Object o : list) {
            String s = text(o);
            if (s == null || s.isBlank()) {
                errors.add(field + " has an empty entry");
            } else {
                out.add(s.strip());
            }
        }
        return out;
    }

    private static List<ChatTurn> history(Object raw, List<String> errors) {
        List<ChatTurn> out = new ArrayList<>();
        if (raw == null) {
            return out;
        }
        if (!(raw instanceof List<?> list)) {
            errors.add("history must be a list");
            return out;
        }
        for (Object o : list) {
            String role = o instanceof Map<?, ?> m ? text(m.get("role")) : null;
            String content = o instanceof Map<?, ?> m ? text(m.get("content")) : null;
            if (role == null || !(role.equals("user") || role.equals("assistant")) || content == null || content.isBlank()) {
                errors.add("each history turn needs role user|assistant and content");
            } else {
                out.add(new ChatTurn(role, content.strip()));
            }
        }
        return out;
    }

    private static String text(Object o) {
        return o == null ? null : String.valueOf(o);
    }
}
