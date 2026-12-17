package com.codelens.qa;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** SQL for conversations and messages. Every conversation lookup is scoped to the calling user. */
@Repository
public class ConversationRepository {

    private final JdbcClient jdbc;

    public ConversationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public UUID insertConversation(UUID userId, UUID repoId, String title) {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into conversations (id, user_id, repo_id, title) values (:id, :user, :repo, :title)")
                .param("id", id)
                .param("user", userId)
                .param("repo", repoId)
                .param("title", title)
                .update();
        return id;
    }

    public Optional<ConversationRow> findForUser(UUID userId, UUID id) {
        return jdbc.sql("select id, repo_id, title, created_at from conversations where id = :id and user_id = :user")
                .param("id", id)
                .param("user", userId)
                .query(ConversationRepository::mapConversation)
                .optional();
    }

    public List<ConversationRow> listForRepo(UUID userId, UUID repoId) {
        return jdbc.sql("select id, repo_id, title, created_at from conversations "
                        + "where user_id = :user and repo_id = :repo order by created_at desc")
                .param("user", userId)
                .param("repo", repoId)
                .query(ConversationRepository::mapConversation)
                .list();
    }

    public boolean deleteForUser(UUID userId, UUID id) {
        return jdbc.sql("delete from conversations where id = :id and user_id = :user")
                        .param("id", id)
                        .param("user", userId)
                        .update()
                > 0;
    }

    public void setTitleIfBlank(UUID id, String title) {
        jdbc.sql("update conversations set title = :title where id = :id and (title is null or title = '')")
                .param("id", id)
                .param("title", title)
                .update();
    }

    public void insertMessage(UUID id, UUID conversationId, String role, String content, String citationsJson,
                              String usageJson, Boolean grounded, Integer latencyMs, String status) {
        jdbc.sql("insert into messages (id, conversation_id, role, content, citations, token_usage, grounded, latency_ms, status) "
                        + "values (:id, :conv, :role, :content, :citations::jsonb, :usage::jsonb, :grounded, :latency, :status)")
                .param("id", id)
                .param("conv", conversationId)
                .param("role", role)
                .param("content", content)
                .param("citations", citationsJson)
                .param("usage", usageJson)
                .param("grounded", grounded)
                .param("latency", latencyMs)
                .param("status", status)
                .update();
    }

    /** Oldest first. */
    public List<MessageRow> listMessages(UUID conversationId) {
        return jdbc.sql("select id, role, content, citations::text as citations, token_usage::text as token_usage, "
                        + "grounded, latency_ms, status, created_at from messages "
                        + "where conversation_id = :conv order by seq")
                .param("conv", conversationId)
                .query(ConversationRepository::mapMessage)
                .list();
    }

    private static ConversationRow mapConversation(ResultSet rs, int n) throws SQLException {
        return new ConversationRow(rs.getObject("id", UUID.class), rs.getObject("repo_id", UUID.class),
                rs.getString("title"), rs.getObject("created_at", OffsetDateTime.class));
    }

    private static MessageRow mapMessage(ResultSet rs, int n) throws SQLException {
        int latency = rs.getInt("latency_ms");
        Integer latencyOrNull = rs.wasNull() ? null : latency;
        boolean grounded = rs.getBoolean("grounded");
        Boolean groundedOrNull = rs.wasNull() ? null : grounded;
        return new MessageRow(rs.getObject("id", UUID.class), rs.getString("role"), rs.getString("content"),
                rs.getString("citations"), rs.getString("token_usage"), groundedOrNull, latencyOrNull,
                rs.getString("status"), rs.getObject("created_at", OffsetDateTime.class));
    }
}
