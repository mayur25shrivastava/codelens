package com.codelens.qa;

import com.codelens.retrieval.RetrievedChunk;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Validates the model's [n] markers against the sources actually sent (docs/RAG_DESIGN.md section 8).
 *
 * <p>Markers inside code fences and inline code are ignored (so {@code args[0]} is not a citation), and
 * markers glued to a word such as {@code items[2]} are ignored. Invalid numbers are stripped from the text.
 * Citation objects come from our stored chunk data, so the model cannot invent a path or line range.
 */
public final class CitationValidator {

    public record Validated(String text, List<Citation> citations, int dropped, boolean grounded) {}

    private static final Pattern CODE = Pattern.compile("```[\\s\\S]*?```|`[^`\\n]*`");
    private static final Pattern CITE = Pattern.compile("(?<![\\w)])\\[(\\d+(?:\\s*,\\s*\\d+)*)\\]");

    private CitationValidator() {}

    public static boolean isRefusal(String text) {
        String normalised = text.strip().replace('’', '\'').toLowerCase(Locale.ROOT);
        return normalised.startsWith("i couldn't find this in the indexed code");
    }

    public static Validated validate(String answer, List<RetrievedChunk> sources) {
        String text = answer == null ? "" : answer.strip();
        if (isRefusal(text)) {
            return new Validated(text, List.of(), 0, false);
        }

        Set<Integer> used = new LinkedHashSet<>();
        int[] dropped = {0};
        StringBuilder out = new StringBuilder();
        Matcher code = CODE.matcher(text);
        int pos = 0;
        while (code.find()) {
            out.append(rewrite(text.substring(pos, code.start()), sources.size(), used, dropped));
            out.append(code.group());
            pos = code.end();
        }
        out.append(rewrite(text.substring(pos), sources.size(), used, dropped));

        List<Citation> citations = new ArrayList<>();
        for (int index : used) {
            RetrievedChunk c = sources.get(index - 1);
            citations.add(new Citation(index, c.chunkId(), c.path(), c.startLine(), c.endLine(), c.symbolName()));
        }
        return new Validated(out.toString(), List.copyOf(citations), dropped[0], !citations.isEmpty());
    }

    private static String rewrite(String segment, int sourceCount, Set<Integer> used, int[] dropped) {
        Matcher m = CITE.matcher(segment);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            StringBuilder replacement = new StringBuilder();
            for (String part : m.group(1).split("\\s*,\\s*")) {
                int n = parse(part);
                if (n >= 1 && n <= sourceCount) {
                    used.add(n);
                    replacement.append('[').append(n).append(']');
                } else {
                    dropped[0]++;
                }
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement.toString()));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static int parse(String digits) {
        if (digits.length() > 6) {
            return -1;
        }
        return Integer.parseInt(digits);
    }
}
