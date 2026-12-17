package com.codelens.eval;

import java.util.List;

/**
 * One evaluation question. expectedFiles is empty exactly for NEGATIVE questions (the feature does not exist, so the
 * right behaviour is a refusal). answerPoints are short literal phrases that a correct answer must contain verbatim.
 * Only verified questions feed the headline numbers.
 */
public record Question(
        String id,
        String text,
        Category category,
        List<ExpectedFile> expectedFiles,
        List<String> answerPoints,
        List<ChatTurn> history,
        boolean verified,
        String notes) {

    /** startLine/endLine are optional (null) and enable the finer range-overlap metric. */
    public record ExpectedFile(String path, Integer startLine, Integer endLine) {
        public boolean hasRange() {
            return startLine != null && endLine != null;
        }
    }

    public record ChatTurn(String role, String content) {}

    public boolean negative() {
        return category == Category.NEGATIVE;
    }
}
