package com.github.marcel615.quantpilot.portfolio.repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.github.marcel615.quantpilot.portfolio.entity.ChangeReason;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioItem;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Saved states of portfolios. A revision is written in the transaction of the change it records, and the writes of a
 * user are serialized by the account lock, so the next number cannot be taken twice; the unique key is the last guard.
 */
@Repository
@Profile("postgres")
@RequiredArgsConstructor
public class PortfolioRevisionRepository {
    private final JdbcClient database;
    private final NamedParameterJdbcTemplate batchDatabase;

    public record Revision(
        UUID id,
        int number,
        ChangeReason reason,
        String memo,
        String name,
        UUID reanalysisId,
        Instant createdAt,
        List<PortfolioItem> items
    ) {}

    public int latestNumber(UUID portfolioId) {
        return database.sql("""
            SELECT COALESCE(MAX(revision_no), 0) FROM quantpilot.portfolio_revisions WHERE portfolio_id = :portfolio
            """).param("portfolio", portfolioId).query(Integer.class).single();
    }

    /** Appends the state after a change and returns its number. */
    public int add(UUID portfolioId, ChangeReason reason, String memo, String name, UUID reanalysisId,
        List<PortfolioItem> items, Instant at) {
        int number = latestNumber(portfolioId) + 1;
        UUID id = UUID.randomUUID();
        database.sql("""
            INSERT INTO quantpilot.portfolio_revisions
                (id, portfolio_id, revision_no, reason, memo, name, reanalysis_id, created_at)
            VALUES (:id, :portfolio, :number, :reason, :memo, :name, :reanalysis, :at)
            """)
            .param("id", id).param("portfolio", portfolioId).param("number", number)
            .param("reason", reason.name()).param("memo", memo, java.sql.Types.VARCHAR)
            .param("name", name).param("reanalysis", reanalysisId, java.sql.Types.OTHER)
            .param("at", OffsetDateTime.ofInstant(at, ZoneOffset.UTC))
            .update();
        List<MapSqlParameterSource> rows = new ArrayList<>();
        for (int order = 0; order < items.size(); order++) {
            PortfolioItem item = items.get(order);
            rows.add(new MapSqlParameterSource().addValue("revision", id).addValue("order", order)
                .addValue("symbol", item.getSymbol())
                .addValue("weight", item.getTargetWeightPercent(), java.sql.Types.NUMERIC)
                .addValue("quantity", item.getQuantity(), java.sql.Types.NUMERIC)
                .addValue("price", item.getAveragePrice(), java.sql.Types.NUMERIC));
        }
        batchDatabase.batchUpdate("""
            INSERT INTO quantpilot.portfolio_revision_items
                (revision_id, item_order, symbol, target_weight_percent, quantity, average_price)
            VALUES (:revision, :order, :symbol, :weight, :quantity, :price)
            """, rows.toArray(MapSqlParameterSource[]::new));
        return number;
    }

    /** The newest {@code limit} revisions below {@code before} (all when null), newest first, with their items. */
    public List<Revision> page(UUID portfolioId, Integer before, int limit) {
        List<Revision> heads = database.sql("""
            SELECT id, revision_no, reason, memo, name, reanalysis_id, created_at
              FROM quantpilot.portfolio_revisions
             WHERE portfolio_id = :portfolio AND revision_no < :before
             ORDER BY revision_no DESC
             LIMIT :limit
            """)
            .param("portfolio", portfolioId).param("before", before == null ? Integer.MAX_VALUE : before)
            .param("limit", limit)
            .query(PortfolioRevisionRepository::head).list();
        return withItems(heads);
    }

    /** The revisions with these numbers, by number. */
    public Map<Integer, Revision> forNumbers(UUID portfolioId, Collection<Integer> numbers) {
        List<Revision> heads = database.sql("""
            SELECT id, revision_no, reason, memo, name, reanalysis_id, created_at
              FROM quantpilot.portfolio_revisions
             WHERE portfolio_id = :portfolio AND revision_no IN (:numbers)
            """)
            .param("portfolio", portfolioId).param("numbers", numbers)
            .query(PortfolioRevisionRepository::head).list();
        Map<Integer, Revision> byNumber = new HashMap<>();
        withItems(heads).forEach(revision -> byNumber.put(revision.number(), revision));
        return byNumber;
    }

    public Optional<Instant> createdAt(UUID portfolioId, int number) {
        return database.sql("""
            SELECT created_at FROM quantpilot.portfolio_revisions
             WHERE portfolio_id = :portfolio AND revision_no = :number
            """)
            .param("portfolio", portfolioId).param("number", number)
            .query((rs, row) -> rs.getObject("created_at", OffsetDateTime.class).toInstant()).optional();
    }

    private List<Revision> withItems(List<Revision> heads) {
        if (heads.isEmpty()) {
            return heads;
        }
        Map<UUID, List<PortfolioItem>> items = new LinkedHashMap<>();
        database.sql("""
            SELECT revision_id, symbol, target_weight_percent, quantity, average_price
              FROM quantpilot.portfolio_revision_items
             WHERE revision_id IN (:ids)
             ORDER BY revision_id, item_order
            """).param("ids", heads.stream().map(Revision::id).toList())
            .query((rs, row) -> {
                items.computeIfAbsent(rs.getObject("revision_id", UUID.class), id -> new ArrayList<>()).add(item(rs));
                return null;
            }).list();
        return heads.stream().map(head -> new Revision(head.id(), head.number(), head.reason(), head.memo(),
            head.name(), head.reanalysisId(), head.createdAt(), items.getOrDefault(head.id(), List.of()))).toList();
    }

    private static Revision head(ResultSet rs, int row) throws SQLException {
        return new Revision(rs.getObject("id", UUID.class), rs.getInt("revision_no"),
            ChangeReason.valueOf(rs.getString("reason")), rs.getString("memo"), rs.getString("name"),
            rs.getObject("reanalysis_id", UUID.class), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
            List.of());
    }

    private static PortfolioItem item(ResultSet rs) throws SQLException {
        BigDecimal weight = rs.getBigDecimal("target_weight_percent");
        return weight != null ? PortfolioItem.planned(rs.getString("symbol"), weight)
            : PortfolioItem.held(rs.getString("symbol"), rs.getBigDecimal("quantity"),
                rs.getBigDecimal("average_price"));
    }
}
