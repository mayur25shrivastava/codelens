package com.codelens.usage;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The append-only usage ledger (table usage_events) and the per-user counts built from it. Days are UTC days. */
@Repository
public class UsageRepository {

    public record Day(LocalDate day, long questions, long inputTokens, long outputTokens, double costUsd) {}

    private final JdbcClient jdbc;

    public UsageRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void record(UUID userId, int inputTokens, int outputTokens, String model, double costUsd, String outcome) {
        jdbc.sql("insert into usage_events (user_id, input_tokens, output_tokens, model, cost_usd, outcome) "
                        + "values (:u, :i, :o, :m, :c, :x)")
                .param("u", userId).param("i", inputTokens).param("o", outputTokens).param("m", model)
                .param("c", costUsd).param("x", outcome).update();
    }

    /** Newest day first; days without questions are absent. */
    public List<Day> daily(UUID userId, int days) {
        OffsetDateTime since = startOfUtcDay(OffsetDateTime.now(ZoneOffset.UTC)).minusDays(Math.max(1, days) - 1L);
        return jdbc.sql("select (created_at at time zone 'UTC')::date as day, count(*) as questions, "
                        + "coalesce(sum(input_tokens), 0) as input_tokens, coalesce(sum(output_tokens), 0) as output_tokens, "
                        + "coalesce(sum(cost_usd), 0) as cost "
                        + "from usage_events where user_id = :u and created_at >= :since group by 1 order by 1 desc")
                .param("u", userId).param("since", since)
                .query((rs, n) -> new Day(rs.getObject("day", LocalDate.class), rs.getLong("questions"),
                        rs.getLong("input_tokens"), rs.getLong("output_tokens"), rs.getBigDecimal("cost").doubleValue()))
                .list();
    }

    public Day today(UUID userId) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        return daily(userId, 1).stream().filter(d -> d.day().equals(today)).findFirst()
                .orElse(new Day(today, 0, 0, 0, 0.0));
    }

    public int countRepos(UUID userId) {
        return jdbc.sql("select count(*) from repositories where created_by = :u").param("u", userId)
                .query(Integer.class).single();
    }

    static OffsetDateTime startOfUtcDay(OffsetDateTime t) {
        return t.withOffsetSameInstant(ZoneOffset.UTC).toLocalDate().atStartOfDay().atOffset(ZoneOffset.UTC);
    }
}
