package com.codelens.repo;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class FileTreeBuilderTest {

    @Test
    void directoriesFirstThenFilesCaseInsensitive() {
        TreeNode tree = FileTreeBuilder.build(List.of(
                new FileEntry("README.md", 10, "markdown"), new FileEntry("src/main/App.java", 20, "java"),
                new FileEntry("src/main/util/Strings.java", 5, "java"), new FileEntry("src/Zeta.txt", 1, "text"),
                new FileEntry("docs/a.md", 2, "markdown"), new FileEntry("Dockerfile", 3, "dockerfile")));
        assertThat(tree.children().stream().map(TreeNode::name)).containsExactly("docs", "src", "Dockerfile", "README.md");
        TreeNode src = tree.children().get(1);
        assertThat(src.path()).isEqualTo("src");
        assertThat(src.children().get(0).name()).isEqualTo("main");
        TreeNode main = src.children().get(0);
        assertThat(main.children().get(0).path()).isEqualTo("src/main/util");
        assertThat(main.children().get(1).path()).isEqualTo("src/main/App.java");
        assertThat(main.children().get(1).children()).isNull();
    }

    @Test
    void emptyAndLineCounts() {
        assertThat(FileTreeBuilder.build(List.of()).children()).isEmpty();
        assertThat(FileTreeBuilder.countLines("")).isZero();
        assertThat(FileTreeBuilder.countLines("a")).isEqualTo(1);
        assertThat(FileTreeBuilder.countLines("a\n")).isEqualTo(1);
        assertThat(FileTreeBuilder.countLines("a\nb")).isEqualTo(2);
        assertThat(FileTreeBuilder.countLines("\n")).isEqualTo(1);
    }
}
