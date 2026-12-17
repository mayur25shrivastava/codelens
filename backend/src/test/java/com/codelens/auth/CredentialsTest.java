package com.codelens.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CredentialsTest {

    @Test
    void emailsAreTrimmedLowerCasedAndChecked() {
        assertThat(Credentials.normalizeEmail("  A@B.co ")).isEqualTo("a@b.co");
        assertThat(Credentials.normalizeEmail("no-at.com")).isNull();
        assertThat(Credentials.normalizeEmail("a@b")).isNull();
        assertThat(Credentials.normalizeEmail("a b@c.de")).isNull();
        assertThat(Credentials.normalizeEmail(null)).isNull();
        assertThat(Credentials.normalizeEmail("x".repeat(250) + "@b.co")).isNull();
    }

    @Test
    void passwordsNeedLengthButNotMoreThanBcryptReads() {
        assertThat(Credentials.passwordProblem("short", "a@b.co")).isNotNull();
        assertThat(Credentials.passwordProblem("correct horse battery", "a@b.co")).isNull();
        assertThat(Credentials.passwordProblem("x".repeat(73), "a@b.co")).isNotNull();
        assertThat(Credentials.passwordProblem("é".repeat(37), "a@b.co")).isNotNull(); // 74 bytes
        assertThat(Credentials.passwordProblem("é".repeat(36), "a@b.co")).isNull(); // 72 bytes
        assertThat(Credentials.passwordProblem("          ", "a@b.co")).isNotNull();
        assertThat(Credentials.passwordProblem("alice@example.com", "alice@example.com")).isNotNull();
        assertThat(Credentials.passwordProblem(null, "a@b.co")).isNotNull();
    }
}
