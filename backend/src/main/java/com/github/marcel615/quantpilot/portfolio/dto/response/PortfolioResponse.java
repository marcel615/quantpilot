package com.github.marcel615.quantpilot.portfolio.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.github.marcel615.quantpilot.portfolio.entity.Portfolio;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioItem;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioKind;

public record PortfolioResponse(
    UUID id,
    PortfolioKind kind,
    String name,
    UUID convertedPortfolioId,
    Instant createdAt,
    Instant updatedAt,
    List<Item> items
) {
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Item(
        String symbol,
        BigDecimal targetWeightPercent,
        BigDecimal quantity,
        BigDecimal averagePrice
    ) {
        public static Item from(PortfolioItem item) {
            return new Item(item.getSymbol(), item.getTargetWeightPercent(), item.getQuantity(),
                item.getAveragePrice());
        }
    }

    public static PortfolioResponse from(Portfolio portfolio) {
        return new PortfolioResponse(portfolio.getId(), portfolio.getKind(), portfolio.getName(),
            portfolio.getConvertedPortfolioId(), portfolio.getCreatedAt(), portfolio.getUpdatedAt(),
            portfolio.getItems().stream().map(Item::from).toList());
    }
}
