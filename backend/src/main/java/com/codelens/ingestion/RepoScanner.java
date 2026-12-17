package com.codelens.ingestion;

import com.codelens.common.error.RepoTooLargeException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.FileVisitor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Walks a cloned repository and returns the files to index.
 *
 * <p>Safety (docs/SECURITY.md T3/T4): symlinks are never followed or read, every file's real path must
 * stay under the scan root, traversal depth is capped, and file-count / byte limits abort the scan.
 */
public final class RepoScanner {

    private static final int MAX_DEPTH = 64;

    public record ScanResult(List<ScannedFile> files, Map<SkipReason, Integer> skipped) {}

    private final FileFilter filter;
    private final IngestionLimits limits;

    public RepoScanner(FileFilter filter, IngestionLimits limits) {
        this.filter = filter;
        this.limits = limits;
    }

    public ScanResult scan(Path root) throws IOException {
        final Path realRoot = root.toRealPath();
        final List<ScannedFile> files = new ArrayList<>();
        final Map<SkipReason, Integer> skipped = new EnumMap<>(SkipReason.class);
        final long[] indexedBytes = {0};

        FileVisitor<Path> visitor = new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (!dir.equals(root) && filter.isSkippedDirectory(dir.getFileName().toString())) {
                    skipped.merge(SkipReason.SKIPPED_DIRECTORY, 1, Integer::sum);
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (attrs.isSymbolicLink()) {
                    skipped.merge(SkipReason.SYMLINK, 1, Integer::sum);
                    return FileVisitResult.CONTINUE;
                }
                if (!attrs.isRegularFile()) {
                    skipped.merge(SkipReason.NOT_REGULAR_FILE, 1, Integer::sum);
                    return FileVisitResult.CONTINUE;
                }
                String rel = toRelative(root, file);
                Optional<SkipReason> pathSkip = filter.checkPath(rel, attrs.size());
                if (pathSkip.isPresent()) {
                    skipped.merge(pathSkip.get(), 1, Integer::sum);
                    return FileVisitResult.CONTINUE;
                }
                if (!file.toRealPath().startsWith(realRoot)) {
                    skipped.merge(SkipReason.SYMLINK, 1, Integer::sum);
                    return FileVisitResult.CONTINUE;
                }

                byte[] bytes = Files.readAllBytes(file);
                Optional<SkipReason> binarySkip = filter.checkBinary(bytes);
                if (binarySkip.isPresent()) {
                    skipped.merge(binarySkip.get(), 1, Integer::sum);
                    return FileVisitResult.CONTINUE;
                }
                String text = decodeUtf8(bytes);
                if (text == null) {
                    skipped.merge(SkipReason.NOT_UTF8, 1, Integer::sum);
                    return FileVisitResult.CONTINUE;
                }
                Optional<SkipReason> textSkip = filter.checkText(text);
                if (textSkip.isPresent()) {
                    skipped.merge(textSkip.get(), 1, Integer::sum);
                    return FileVisitResult.CONTINUE;
                }

                if (files.size() >= limits.maxFiles()) {
                    throw new RepoTooLargeException("Repository has more than " + limits.maxFiles() + " indexable files.");
                }
                indexedBytes[0] += bytes.length;
                if (indexedBytes[0] > limits.maxIndexedBytes()) {
                    throw new RepoTooLargeException(
                            "Repository exceeds the indexable size limit of " + limits.maxIndexedBytes() + " bytes.");
                }
                files.add(new ScannedFile(rel, LanguageDetector.detect(rel), text, ContentHasher.sha256Hex(text), bytes.length));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) {
                skipped.merge(SkipReason.UNREADABLE, 1, Integer::sum);
                return FileVisitResult.CONTINUE;
            }
        };

        // No FileVisitOption.FOLLOW_LINKS: symlinks are reported as symbolic links and not traversed.
        Files.walkFileTree(root, EnumSet.noneOf(java.nio.file.FileVisitOption.class), MAX_DEPTH, visitor);
        files.sort(Comparator.comparing(ScannedFile::path));
        return new ScanResult(List.copyOf(files), skipped);
    }

    private static String toRelative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    private static String decodeUtf8(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }
}
