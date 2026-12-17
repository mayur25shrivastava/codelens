package com.codelens.eval;

/**
 * One configuration to measure. Index-time choices (chunker, header) need a separate index; the rest apply at query
 * time on top of an index. search: vector | keyword | hybrid.
 */
public record EvalConfig(
        String name, String chunker, boolean header, String search, boolean rerank, boolean rewrite, int k, boolean merge) {

    public static final String CHUNKER_LINE = "line";
    public static final String CHUNKER_AST = "java-ast";

    public record IndexProfile(String chunker, boolean header) {
        public String key() {
            return chunker + (header ? "+header" : "+noheader");
        }
    }

    public IndexProfile profile() {
        return new IndexProfile(chunker, header);
    }

    /** Rewrite and rerank call an LLM, whose answers can vary between runs, so those configs are repeated. */
    public boolean nondeterministic() {
        return rerank || rewrite;
    }
}
