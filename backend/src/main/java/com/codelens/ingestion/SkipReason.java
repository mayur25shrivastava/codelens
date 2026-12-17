package com.codelens.ingestion;

public enum SkipReason {
    SKIPPED_DIRECTORY,
    SYMLINK,
    NOT_REGULAR_FILE,
    EMPTY,
    TOO_LARGE,
    LOCKFILE,
    MINIFIED_OR_MAP,
    BINARY_EXTENSION,
    SECRET_FILE,
    BINARY_CONTENT,
    NOT_UTF8,
    SECRET_CONTENT,
    GENERATED,
    UNREADABLE
}
