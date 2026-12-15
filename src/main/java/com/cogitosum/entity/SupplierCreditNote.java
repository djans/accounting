package com.cogitosum.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "supplier_credit_notes", uniqueConstraints = @UniqueConstraint(
        name = "uk_supplier_credit_company_number", columnNames = {"company_id", "credit_number"}))
public class SupplierCreditNote implements CompanyOwned {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "company_id", nullable = false, updatable = false)
    private Company company;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "source_bill_id", nullable = false, updatable = false)
    private Bill sourceBill;
    @Column(name = "credit_number", nullable = false, length = 100)
    private String creditNumber;
    @Column(name = "credit_date", nullable = false)
    private LocalDate creditDate;
    @Column(nullable = false, length = 1000)
    private String reason;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private SupplierCreditStatus status = SupplierCreditStatus.DRAFT;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal subtotal = BigDecimal.ZERO;
    @Column(name = "total_tax", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalTax = BigDecimal.ZERO;
    @Column(name = "total_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalAmount = BigDecimal.ZERO;
    @Column(name = "issued_at")
    private LocalDateTime issuedAt;
    @Column(name = "journal_id")
    private Long journalId;
    @OneToMany(mappedBy = "creditNote", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("lineNumber ASC")
    private List<SupplierCreditLine> lines = new ArrayList<>();
    @OneToMany(mappedBy = "creditNote", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("id ASC")
    private List<SupplierCreditTaxLine> taxLines = new ArrayList<>();
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    @PrePersist
    void onCreate() { createdAt = LocalDateTime.now(); }

    @Override public Company getCompany() { return company; }
    @Override public void setCompany(Company company) { this.company = company; }
    public Long getId() { return id; }
    public Bill getSourceBill() { return sourceBill; }
    public void setSourceBill(Bill sourceBill) { this.sourceBill = sourceBill; }
    public String getCreditNumber() { return creditNumber; }
    public void setCreditNumber(String creditNumber) { this.creditNumber = creditNumber; }
    public LocalDate getCreditDate() { return creditDate; }
    public void setCreditDate(LocalDate creditDate) { this.creditDate = creditDate; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public SupplierCreditStatus getStatus() { return status; }
    public void setStatus(SupplierCreditStatus status) { this.status = status; }
    public BigDecimal getSubtotal() { return subtotal; }
    public void setSubtotal(BigDecimal subtotal) { this.subtotal = subtotal; }
    public BigDecimal getTotalTax() { return totalTax; }
    public void setTotalTax(BigDecimal totalTax) { this.totalTax = totalTax; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public void setTotalAmount(BigDecimal totalAmount) { this.totalAmount = totalAmount; }
    public LocalDateTime getIssuedAt() { return issuedAt; }
    public void setIssuedAt(LocalDateTime issuedAt) { this.issuedAt = issuedAt; }
    public Long getJournalId() { return journalId; }
    public void setJournalId(Long journalId) { this.journalId = journalId; }
    public List<SupplierCreditLine> getLines() { return lines; }
    public List<SupplierCreditTaxLine> getTaxLines() { return taxLines; }
    public void setLines(List<SupplierCreditLine> value) {
        lines.clear();
        if (value != null) lines.addAll(value);
    }
    public void setTaxLines(List<SupplierCreditTaxLine> value) {
        taxLines.clear();
        if (value != null) taxLines.addAll(value);
    }
}
