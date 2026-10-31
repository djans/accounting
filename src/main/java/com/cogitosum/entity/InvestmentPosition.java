package com.cogitosum.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;

@Entity
@Table(name = "investment_positions",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_investment_positions_snapshot_symbol",
                columnNames = {"snapshot_id", "symbol"}))
public class InvestmentPosition {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "snapshot_id", nullable = false, updatable = false)
    private InvestmentSnapshot snapshot;

    @Column(nullable = false, length = 64)
    private String symbol;

    @Column(nullable = false, length = 255)
    private String description;

    @Column(nullable = false, precision = 24, scale = 8)
    private BigDecimal quantity;

    @Column(name = "average_unit_cost", nullable = false, precision = 24, scale = 8)
    private BigDecimal averageUnitCost;

    @Column(name = "acquisition_value", nullable = false, precision = 19, scale = 2)
    private BigDecimal acquisitionValue;

    @Column(name = "market_price", nullable = false, precision = 24, scale = 8)
    private BigDecimal marketPrice;

    @Column(name = "day_change_amount", precision = 19, scale = 2)
    private BigDecimal dayChangeAmount;

    @Column(name = "day_change_percent", precision = 10, scale = 5)
    private BigDecimal dayChangePercent;

    @Column(name = "market_value", nullable = false, precision = 19, scale = 2)
    private BigDecimal marketValue;

    @Column(name = "accrued_interest", precision = 19, scale = 2)
    private BigDecimal accruedInterest;

    @Column(name = "unrealized_gain", precision = 19, scale = 2)
    private BigDecimal unrealizedGain;

    @Column(name = "unrealized_gain_percent", precision = 10, scale = 5)
    private BigDecimal unrealizedGainPercent;

    @Column(name = "borrowing_value", precision = 19, scale = 2)
    private BigDecimal borrowingValue;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public InvestmentSnapshot getSnapshot() { return snapshot; }
    public void setSnapshot(InvestmentSnapshot snapshot) { this.snapshot = snapshot; }
    public String getSymbol() { return symbol; }
    public void setSymbol(String symbol) { this.symbol = symbol; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
    public BigDecimal getAverageUnitCost() { return averageUnitCost; }
    public void setAverageUnitCost(BigDecimal averageUnitCost) { this.averageUnitCost = averageUnitCost; }
    public BigDecimal getAcquisitionValue() { return acquisitionValue; }
    public void setAcquisitionValue(BigDecimal acquisitionValue) { this.acquisitionValue = acquisitionValue; }
    public BigDecimal getMarketPrice() { return marketPrice; }
    public void setMarketPrice(BigDecimal marketPrice) { this.marketPrice = marketPrice; }
    public BigDecimal getDayChangeAmount() { return dayChangeAmount; }
    public void setDayChangeAmount(BigDecimal dayChangeAmount) { this.dayChangeAmount = dayChangeAmount; }
    public BigDecimal getDayChangePercent() { return dayChangePercent; }
    public void setDayChangePercent(BigDecimal dayChangePercent) { this.dayChangePercent = dayChangePercent; }
    public BigDecimal getMarketValue() { return marketValue; }
    public void setMarketValue(BigDecimal marketValue) { this.marketValue = marketValue; }
    public BigDecimal getAccruedInterest() { return accruedInterest; }
    public void setAccruedInterest(BigDecimal accruedInterest) { this.accruedInterest = accruedInterest; }
    public BigDecimal getUnrealizedGain() { return unrealizedGain; }
    public void setUnrealizedGain(BigDecimal unrealizedGain) { this.unrealizedGain = unrealizedGain; }
    public BigDecimal getUnrealizedGainPercent() { return unrealizedGainPercent; }
    public void setUnrealizedGainPercent(BigDecimal unrealizedGainPercent) {
        this.unrealizedGainPercent = unrealizedGainPercent;
    }
    public BigDecimal getBorrowingValue() { return borrowingValue; }
    public void setBorrowingValue(BigDecimal borrowingValue) { this.borrowingValue = borrowingValue; }
}
