package com.github.marcel615.quantpilot.portfolio.repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
@Profile("postgres")
@RequiredArgsConstructor
public class WeightRangeRepository {
    private final JdbcClient database;
    private final NamedParameterJdbcTemplate batchDatabase;

    public record Entry(UUID actualId, UUID planId, String symbol, BigDecimal tolerance) {}

    public List<Entry> forUser(UUID userId) {
        return database.sql("""
            SELECT r.actual_id, r.plan_id, r.symbol, r.tolerance
              FROM quantpilot.portfolio_weight_ranges r
              JOIN quantpilot.portfolios a ON a.id = r.actual_id
              JOIN quantpilot.portfolios p ON p.id = r.plan_id
             WHERE a.user_id = :user AND p.user_id = :user AND a.kind = 'ACTUAL' AND p.kind = 'PLAN'
             ORDER BY r.actual_id, r.plan_id, r.symbol
            """).param("user", userId).query(Entry.class).list();
    }

    public void replace(UUID actualId, UUID planId, Map<String, BigDecimal> ranges) {
        database.sql("""
            DELETE FROM quantpilot.portfolio_weight_ranges WHERE actual_id = :actual AND plan_id = :plan
            """).param("actual", actualId).param("plan", planId).update();
        if (!ranges.isEmpty()) {
            var values = ranges.entrySet().stream().map(entry -> new MapSqlParameterSource()
                .addValue("actual", actualId).addValue("plan", planId)
                .addValue("symbol", entry.getKey()).addValue("tolerance", entry.getValue()))
                .toArray(MapSqlParameterSource[]::new);
            batchDatabase.batchUpdate("""
                INSERT INTO quantpilot.portfolio_weight_ranges (actual_id, plan_id, symbol, tolerance)
                VALUES (:actual, :plan, :symbol, :tolerance)
                """, values);
        }
    }
}
