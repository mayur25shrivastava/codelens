package com.codelens.auth;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class UserRepository {

    public record UserRow(UUID id, String email, String passwordHash, String role) {}

    private final JdbcClient jdbc;

    public UserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<UserRow> findByEmail(String email) {
        return jdbc.sql("select id, email, password_hash, role from users where email = :e")
                .param("e", email).query(UserRepository::map).optional();
    }

    public Optional<UserRow> findById(UUID id) {
        return jdbc.sql("select id, email, password_hash, role from users where id = :id")
                .param("id", id).query(UserRepository::map).optional();
    }

    /** Throws DuplicateKeyException when the email is taken (UNIQUE constraint decides, so races are safe). */
    public UserRow insert(String email, String passwordHash) {
        return jdbc.sql("insert into users (email, password_hash) values (:e, :h) returning id, email, password_hash, role")
                .param("e", email).param("h", passwordHash).query(UserRepository::map).single();
    }

    private static UserRow map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new UserRow(rs.getObject("id", UUID.class), rs.getString("email"), rs.getString("password_hash"),
                rs.getString("role"));
    }
}
