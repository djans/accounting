package com.cogitosum.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "fiscal_year_audit_events", indexes = {
        @Index(name = "idx_fiscal_year_audit_company", columnList = "company_id"),
        @Index(name = "idx_fiscal_year_audit_fiscal_year", columnList = "fiscal_year_id, occurred_at")
})
public class FiscalYearAuditEvent implements CompanyOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false, updatable = false)
    private Company company;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fiscal_year_id", nullable = false, updatable = false)
    private FiscalYear fiscalYear;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private FiscalYearAuditEventType eventType;

    @Column(nullable = false)
    private LocalDate eventDate;

    @Column(nullable = false)
    private LocalDateTime occurredAt;

    @Column(nullable = false, length = 500)
    private String actor;

    @Column(nullable = false)
    private String fiscalYearLabel;

    @Column(nullable = false)
    private LocalDate fiscalYearStartDate;

    @Column(nullable = false)
    private LocalDate fiscalYearEndDate;

    @Column(precision = 19, scale = 2)
    private BigDecimal netIncome;

    @Column(length = 255)
    private String journalNumber;

    @PrePersist
    protected void onCreate() {
        if (occurredAt == null) {
            occurredAt = LocalDateTime.now();
        }
    }

    @Override
    public Company getCompany() {
        return company;
    }

    @Override
    public void setCompany(Company company) {
        this.company = company;
    }

    public Long getId() {
        return id;
    }

    public FiscalYear getFiscalYear() {
        return fiscalYear;
    }

    public void setFiscalYear(FiscalYear fiscalYear) {
        this.fiscalYear = fiscalYear;
    }

    public FiscalYearAuditEventType getEventType() {
        return eventType;
    }

    public void setEventType(FiscalYearAuditEventType eventType) {
        this.eventType = eventType;
    }

    public LocalDate getEventDate() {
        return eventDate;
    }

    public void setEventDate(LocalDate eventDate) {
        this.eventDate = eventDate;
    }

    public LocalDateTime getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(LocalDateTime occurredAt) {
        this.occurredAt = occurredAt;
    }

    public String getActor() {
        return actor;
    }

    public void setActor(String actor) {
        this.actor = actor;
    }

    public String getFiscalYearLabel() {
        return fiscalYearLabel;
    }

    public void setFiscalYearLabel(String fiscalYearLabel) {
        this.fiscalYearLabel = fiscalYearLabel;
    }

    public LocalDate getFiscalYearStartDate() {
        return fiscalYearStartDate;
    }

    public void setFiscalYearStartDate(LocalDate fiscalYearStartDate) {
        this.fiscalYearStartDate = fiscalYearStartDate;
    }

    public LocalDate getFiscalYearEndDate() {
        return fiscalYearEndDate;
    }

    public void setFiscalYearEndDate(LocalDate fiscalYearEndDate) {
        this.fiscalYearEndDate = fiscalYearEndDate;
    }

    public BigDecimal getNetIncome() {
        return netIncome;
    }

    public void setNetIncome(BigDecimal netIncome) {
        this.netIncome = netIncome;
    }

    public String getJournalNumber() {
        return journalNumber;
    }

    public void setJournalNumber(String journalNumber) {
        this.journalNumber = journalNumber;
    }
}
