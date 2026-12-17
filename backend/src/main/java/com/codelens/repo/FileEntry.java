package com.codelens.repo;

/** One indexed file as listed for the tree (content is fetched separately). */
public record FileEntry(String path, long sizeBytes, String language) {}
