package com.codelens.repo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.codelens.common.error.InvalidRepoUrlException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class RepoUrlValidatorTest {

    @Test
    void normalizesCaseGitSuffixAndTrailingSlash() {
        NormalizedRepoUrl n = RepoUrlValidator.validate("  HTTPS://GitHub.com/Spring-Projects/Spring-Petclinic.git/ ");
        assertThat(n.owner()).isEqualTo("spring-projects");
        assertThat(n.name()).isEqualTo("spring-petclinic");
        assertThat(n.url()).isEqualTo("https://github.com/spring-projects/spring-petclinic");
        assertThat(n.cloneUrl()).isEqualTo("https://github.com/spring-projects/spring-petclinic.git");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
        "   ", "http://github.com/a/b", "file:///etc/passwd", "ssh://git@github.com/a/b", "git@github.com:a/b.git",
        "https://evil.com/a/b", "https://github.com.evil.com/a/b", "https://evilgithub.com/a/b",
        "https://github.com@evil.com/a/b", "https://user:pw@github.com/a/b", "https://github.com:443/a/b",
        "https://github.com./a/b", "https://www.github.com/a/b", "https://gist.github.com/a/b",
        "https://github.com/a", "https://github.com/a/b/c", "https://github.com/a/b/tree/main",
        "https://github.com/a/b?x=1", "https://github.com/a/b#frag", "https://github.com/a/../b",
        "https://github.com/a/..", "https://github.com/a/.", "https://github.com/a/%2e%2e",
        "https://github.com/a/b%2Fc", "https://github.com/a\\b", "https://github.com/a/b\nhttps://evil.com",
        "https://github.com/a/b c", "https://github.com//b", "https://github.com/-a/b",
        "https://github.com/a/b.git.git", "https://127.0.0.1/a/b", "https://localhost/a/b",
        "https://github.com/а/b", "javascript:alert(1)"
    })
    void rejectsHostileOrUnsupportedUrls(String url) {
        assertThatThrownBy(() -> RepoUrlValidator.validate(url)).isInstanceOf(InvalidRepoUrlException.class);
    }

    @Test
    void rejectsOverlongOwnerAndName() {
        assertThatThrownBy(() -> RepoUrlValidator.validate("https://github.com/" + "a".repeat(40) + "/b"))
                .isInstanceOf(InvalidRepoUrlException.class);
        assertThatThrownBy(() -> RepoUrlValidator.validate("https://github.com/a/" + "b".repeat(101)))
                .isInstanceOf(InvalidRepoUrlException.class);
    }
}
