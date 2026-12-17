package com.codelens.chunking;

/**
 * A contiguous piece of a file. Lines are 1-based and inclusive. {@code symbolName} is null for line chunks.
 * {@code signature} (optional) is extra context that is embedded but never shown or cited, e.g. a method's
 * declaration or the member signatures of a class.
 */
public record CodeChunk(int startLine, int endLine, String content, String symbolName, String symbolType,
                        String signature) {

    public CodeChunk(int startLine, int endLine, String content, String symbolName, String symbolType) {
        this(startLine, endLine, content, symbolName, symbolType, null);
    }
}
