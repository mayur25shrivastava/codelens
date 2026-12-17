package com.codelens.qa;

import java.util.UUID;

/** A validated citation. Built from stored chunk data, never from model-written text. */
public record Citation(int index, UUID chunkId, String path, int startLine, int endLine, String symbol) {}
