package com.github.marcel615.quantpilot.portfolio.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.github.marcel615.quantpilot.portfolio.entity.ReanalysisStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The analyses of investment plans: at most one undecided per plan, and every decided one stays. */
@Repository
@Profile("postgres")
@RequiredArgsConstructor
public class ReanalysisRepository {
    private final JdbcClient database;

    public record Summary(
        UUID id,
        UUID portfolioId,
        int baseRevision,
        ReanalysisStatus status,
        LocalDate periodStart,
        LocalDate periodEnd,
        String chosenProfile,
        Instant createdAt,
        Instant decidedAt
    ) {}

    public record Row(Summary summary, String result) {}

    private static final String COLUMNS = """
        id, portfolio_id, base_revision_no, status, period_start, period_end, chosen_profile, created_at, decided_at
        """;

    /** Saves the analysis as the undecided one, replacing the previous undecided analysis of the plan. */
    public void replacePending(UUID id, UUID portfolioId, int baseRevision, LocalDate start, LocalDate end,
        String result, Instant at) {
        database.sql("""
            DELETE FROM quantpilot.portfolio_reanalyses WHERE portfolio_id = :portfolio AND status = 'PENDING'
            """).param("portfolio", portfolioId).update();
        database.sql("""
            INSERT INTO quantpilot.portfolio_reanalyses
                (id, portfolio_id, base_revision_no, status, period_start, period_end, result, created_at)
            VALUES (:id, :portfolio, :base, 'PENDING', :start, :end, :result, :at)
            """)
            .param("id", id).param("portfolio", portfolioId).param("base", baseRevision)
            .param("start", start).param("end", end).param("result", result)
            .param("at", OffsetDateTime.ofInstant(at, ZoneOffset.UTC)).update();
    }

    public Optional<Row> pending(UUID portfolioId) {
        return database.sql("SELECT " + COLUMNS + ", result FROM quantpilot.portfolio_reanalyses "
            + "WHERE portfolio_id = :portfolio AND status = 'PENDING'")
            .param("portfolio", portfolioId).query(ReanalysisRepository::row).optional();
    }

    public Optional<Row> find(UUID id, UUID portfolioId) {
        return database.sql("SELECT " + COLUMNS + ", result FROM quantpilot.portfolio_reanalyses "
            + "WHERE id = :id AND portfolio_id = :portfolio")
            .param("id", id).param("portfolio", portfolioId).query(ReanalysisRepository::row).optional();
    }

    public void decide(UUID id, ReanalysisStatus status, String profile, Instant at) {
        database.sql("""
            UPDATE quantpilot.portfolio_reanalyses
               SET status = :status, chosen_profile = :profile, decided_at = :at
             WHERE id = :id
            """)
            .param("id", id).param("status", status.name()).param("profile", profile, java.sql.Types.VARCHAR)
            .param("at", OffsetDateTime.ofInstant(at, ZoneOffset.UTC)).update();
    }

    /** The newest decided analyses of the plan, without their saved results. */
    public List<Summary> decided(UUID portfolioId, int limit) {
        return database.sql("SELECT " + COLUMNS + " FROM quantpilot.portfolio_reanalyses "
            + "WHERE portfolio_id = :portfolio AND status <> 'PENDING' ORDER BY decided_at DESC, id LIMIT :limit")
            .param("portfolio", portfolioId).param("limit", limit)
            .query(ReanalysisRepository::summary).list();
    }

    private static Row row(ResultSet rs, int row) throws SQLException {
        return new Row(summary(rs, row), rs.getString("result"));
    }

    private static Summary summary(ResultSet rs, int row) throws SQLException {
        OffsetDateTime decided = rs.getObject("decided_at", OffsetDateTime.class);
        return new Summary(rs.getObject("id", UUID.class), rs.getObject("portfolio_id", UUID.class),
            rs.getInt("base_revision_no"), ReanalysisStatus.valueOf(rs.getString("status")),
            rs.getObject("period_start", LocalDate.class), rs.getObject("period_end", LocalDate.class),
            rs.getString("chosen_profile"), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
            decided == null ? null : decided.toInstant());
    }
}
