package com.cogitosum.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "bank_reconciliation_report_lines",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_bank_reconciliation_report_journal_entry",
                columnNames = {"session_id", "journal_entry_id"}))
public class BankReconciliationLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "session_id", nullable = false)
    private BankReconciliationSession session;

    @Column(name = "journal_entry_id", nullable = false)
    private Long journalEntryId;

    @Enumerated(EnumType.STRING)
    @Column(name = "transaction_type", nullable = false, length = 32)
    private BankReconciliationLineType transactionType;

    @Column(name = "transaction_date", nullable = false)
    private LocalDate transactionDate;

    @Column(name = "document_number", length = 100)
    private String documentNumber;

    @Column(length = 255)
    private String name;

    @Column(length = 500)
    private String description;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "statement_transaction_id")
    private Long statementTransactionId;

    @Column(name = "statement_transaction_date")
    private LocalDate statementTransactionDate;

    @Column(name = "statement_description", length = 1000)
    private String statementDescription;

    @Column(name = "statement_reference", length = 500)
    private String statementReference;

    @Column(name = "statement_fit_id", length = 255)
    private String statementFitId;

    @Column(name = "statement_source_hash", length = 64)
    private String statementSourceHash;

    @Column(name = "statement_amount", precision = 19, scale = 2)
    private BigDecimal statementAmount;

    @Column(name = "source_document_type", length = 32)
    private String sourceDocumentType;

    @Column(name = "source_document_id")
    private Long sourceDocumentId;

    @Column(name = "source_status_before", length = 32)
    private String sourceStatusBefore;

    public Long getId() {
        return id;
    }

    public BankReconciliationSession getSession() {
        return session;
    }

    public void setSession(BankReconciliationSession session) {
        this.session = session;
    }

    public Long getJournalEntryId() {
        return journalEntryId;
    }

    public void setJournalEntryId(Long journalEntryId) {
        this.journalEntryId = journalEntryId;
    }

    public BankReconciliationLineType getTransactionType() {
        return transactionType;
    }

    public void setTransactionType(BankReconciliationLineType transactionType) {
        this.transactionType = transactionType;
    }

    public LocalDate getTransactionDate() {
        return transactionDate;
    }

    public void setTransactionDate(LocalDate transactionDate) {
        this.transactionDate = transactionDate;
    }

    public String getDocumentNumber() {
        return documentNumber;
    }

    public void setDocumentNumber(String documentNumber) {
        this.documentNumber = documentNumber;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public Long getStatementTransactionId() {
        return statementTransactionId;
    }

    public void setStatementTransactionId(Long statementTransactionId) {
        this.statementTransactionId = statementTransactionId;
    }

    public LocalDate getStatementTransactionDate() {
        return statementTransactionDate;
    }

    public void setStatementTransactionDate(LocalDate statementTransactionDate) {
        this.statementTransactionDate = statementTransactionDate;
    }

    public String getStatementDescription() {
        return statementDescription;
    }

    public void setStatementDescription(String statementDescription) {
        this.statementDescription = statementDescription;
    }

    public String getStatementReference() {
        return statementReference;
    }

    public void setStatementReference(String statementReference) {
        this.statementReference = statementReference;
    }

    public String getStatementFitId() {
        return statementFitId;
    }

    public void setStatementFitId(String statementFitId) {
        this.statementFitId = statementFitId;
    }

    public String getStatementSourceHash() {
        return statementSourceHash;
    }

    public void setStatementSourceHash(String statementSourceHash) {
        this.statementSourceHash = statementSourceHash;
    }

    public BigDecimal getStatementAmount() {
        return statementAmount;
    }

    public void setStatementAmount(BigDecimal statementAmount) {
        this.statementAmount = statementAmount;
    }

    public String getSourceDocumentType() {
        return sourceDocumentType;
    }

    public void setSourceDocumentType(String sourceDocumentType) {
        this.sourceDocumentType = sourceDocumentType;
    }

    public Long getSourceDocumentId() {
        return sourceDocumentId;
    }

    public void setSourceDocumentId(Long sourceDocumentId) {
        this.sourceDocumentId = sourceDocumentId;
    }

    public String getSourceStatusBefore() {
        return sourceStatusBefore;
    }

    public void setSourceStatusBefore(String sourceStatusBefore) {
        this.sourceStatusBefore = sourceStatusBefore;
    }
}
