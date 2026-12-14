package com.github.marcel615.quantpilot.portfolio.entity;

import java.math.BigDecimal;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** A plan item has a target weight; an actual item has a quantity and the average purchase price of it. */
@Getter
@Embeddable
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PortfolioItem {
    @Column(nullable = false)
    private String symbol;

    @Column(name = "target_weight_percent")
    private BigDecimal targetWeightPercent;

    private BigDecimal quantity;

    @Column(name = "average_price")
    private BigDecimal averagePrice;

    private PortfolioItem(String symbol, BigDecimal targetWeightPercent, BigDecimal quantity, BigDecimal averagePrice) {
        this.symbol = symbol;
        this.targetWeightPercent = targetWeightPercent;
        this.quantity = quantity;
        this.averagePrice = averagePrice;
    }

    public static PortfolioItem planned(String symbol, BigDecimal targetWeightPercent) {
        return new PortfolioItem(symbol, targetWeightPercent, null, null);
    }

    public static PortfolioItem held(String symbol, BigDecimal quantity, BigDecimal averagePrice) {
        return new PortfolioItem(symbol, null, quantity, averagePrice);
    }
}
