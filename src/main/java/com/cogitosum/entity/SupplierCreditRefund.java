package com.cogitosum.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "supplier_credit_refunds", uniqueConstraints = @UniqueConstraint(
        name = "uk_supplier_credit_refund_reference", columnNames = {"company_id", "reference"}))
public class SupplierCreditRefund implements CompanyOwned {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "company_id", nullable = false, updatable = false)
    private Company company;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "credit_note_id", nullable = false)
    private SupplierCreditNote creditNote;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bank_account_id", nullable = false)
    private ChartOfAccount bankAccount;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(name = "refund_date", nullable = false)
    private LocalDate refundDate;
    @Column(length = 255)
    private String reference;
    @Column(nullable = false, length = 1000)
    private String reason;
    @Column(name = "journal_id")
    private Long journalId;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    @PrePersist void onCreate() { createdAt = LocalDateTime.now(); }
    @Override public Company getCompany() { return company; }
    @Override public void setCompany(Company value) { company = value; }
    public Long getId() { return id; }
    public SupplierCreditNote getCreditNote() { return creditNote; }
    public void setCreditNote(SupplierCreditNote value) { creditNote = value; }
    public ChartOfAccount getBankAccount() { return bankAccount; }
    public void setBankAccount(ChartOfAccount value) { bankAccount = value; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal value) { amount = value; }
    public LocalDate getRefundDate() { return refundDate; }
    public void setRefundDate(LocalDate value) { refundDate = value; }
    public String getReference() { return reference; }
    public void setReference(String value) { reference = value; }
    public String getReason() { return reason; }
    public void setReason(String value) { reason = value; }
    public Long getJournalId() { return journalId; }
    public void setJournalId(Long value) { journalId = value; }
}
