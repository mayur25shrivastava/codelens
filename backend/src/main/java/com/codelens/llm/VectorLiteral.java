package com.codelens.llm;

/** Formats a float[] as a pgvector text literal, e.g. [0.1,0.2]. Bind with ?::vector or :x::vector. */
public final class VectorLiteral {

    private VectorLiteral() {}

    public static String of(float[] v) {
        StringBuilder sb = new StringBuilder(v.length * 9 + 2).append('[');
        for (int i = 0; i < v.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(v[i]);
        }
        return sb.append(']').toString();
    }
}
