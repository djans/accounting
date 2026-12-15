package com.cogitosum.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "card_liability_settlements", uniqueConstraints = @UniqueConstraint(
        name = "uk_card_settlements_company_card_reference",
        columnNames = {"company_id", "card_account_id", "statement_reference"}))
public class CardLiabilitySettlement implements CompanyOwned {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false, updatable = false)
    private Company company;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "card_account_id", nullable = false)
    private ChartOfAccount cardAccount;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "bank_account_id", nullable = false)
    private ChartOfAccount bankAccount;

    @Column(name = "settlement_date", nullable = false)
    private LocalDate settlementDate;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "statement_reference", nullable = false, length = 120)
    private String statementReference;

    @OneToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "journal_id", nullable = false, unique = true)
    private GeneralJournal journal;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) createdAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    @Override public Company getCompany() { return company; }
    @Override public void setCompany(Company company) { this.company = company; }
    public ChartOfAccount getCardAccount() { return cardAccount; }
    public void setCardAccount(ChartOfAccount value) { cardAccount = value; }
    public ChartOfAccount getBankAccount() { return bankAccount; }
    public void setBankAccount(ChartOfAccount value) { bankAccount = value; }
    public LocalDate getSettlementDate() { return settlementDate; }
    public void setSettlementDate(LocalDate value) { settlementDate = value; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal value) { amount = value; }
    public String getStatementReference() { return statementReference; }
    public void setStatementReference(String value) { statementReference = value; }
    public GeneralJournal getJournal() { return journal; }
    public void setJournal(GeneralJournal value) { journal = value; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
