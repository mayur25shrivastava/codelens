package com.codelens.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codelens.common.error.RepoTooLargeException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RepoScannerTest {

    @TempDir
    Path root;

    @TempDir
    Path outside;

    private static final IngestionLimits LIMITS = new IngestionLimits(100, 10_000, 1_000_000);

    private void write(String rel, String content) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, content);
    }

    @Test
    void indexesOnlyAllowedFilesAndNeverFollowsSymlinks() throws Exception {
        Files.writeString(outside.resolve("secret.txt"), "TOP SECRET OUTSIDE");
        write("src/Main.java", "class Main {}\n");
        write("README.md", "# hi\n");
        write(".env", "API_KEY=1\n");
        write(".env.example", "API_KEY=changeme\n");
        write("node_modules/x/index.js", "module.exports=1\n");
        write(".git/config", "[core]\n");
        write("keys/id_rsa", "x\n");
        write("a/b/key.txt", "-----BEGIN PRIVATE KEY-----\nabc\n");
        write("empty.txt", "");
        Files.write(root.resolve("bin.txt"), new byte[] {1, 0, 2});
        Files.write(root.resolve("latin1.txt"), new byte[] {(byte) 0xE9, (byte) 0xE8, 'a'});
        boolean symlinks = true; // Windows needs admin/developer mode to create symlinks; Linux CI always can
        try {
            Files.createSymbolicLink(root.resolve("link.txt"), outside.resolve("secret.txt"));
            Files.createSymbolicLink(root.resolve("linkdir"), outside);
        } catch (java.io.IOException | UnsupportedOperationException e) {
            symlinks = false;
        }

        RepoScanner.ScanResult r = new RepoScanner(new FileFilter(LIMITS), LIMITS).scan(root);

        List<String> paths = r.files().stream().map(ScannedFile::path).toList();
        assertThat(paths).containsExactly(".env.example", "README.md", "src/Main.java");
        assertThat(r.files()).noneMatch(f -> f.content().contains("OUTSIDE"));
        if (symlinks) {
    assertThat(r.skipped().get(SkipReason.SYMLINK)).isGreaterThanOrEqualTo(2);
}
        assertThat(r.skipped().get(SkipReason.SKIPPED_DIRECTORY)).isEqualTo(2);
        assertThat(r.skipped().get(SkipReason.SECRET_FILE)).isEqualTo(2);
        assertThat(r.skipped().get(SkipReason.SECRET_CONTENT)).isEqualTo(1);
        assertThat(r.skipped().get(SkipReason.NOT_UTF8)).isEqualTo(1);
    }

    @Test
    void enforcesFileCountAndByteLimits() throws Exception {
        write("a.txt", "one\n");
        write("b.txt", "two\n");
        write("c.txt", "three\n");
        assertThatThrownBy(() -> {
                    IngestionLimits l = new IngestionLimits(2, 10_000, 1_000_000);
                    new RepoScanner(new FileFilter(l), l).scan(root);
                })
                .isInstanceOf(RepoTooLargeException.class);
        assertThatThrownBy(() -> {
                    IngestionLimits l = new IngestionLimits(100, 10_000, 5);
                    new RepoScanner(new FileFilter(l), l).scan(root);
                })
                .isInstanceOf(RepoTooLargeException.class);
    }
}
