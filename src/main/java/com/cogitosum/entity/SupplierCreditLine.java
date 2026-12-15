package com.cogitosum.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "supplier_credit_lines")
public class SupplierCreditLine {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "credit_note_id", nullable = false)
    private SupplierCreditNote creditNote;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "source_bill_line_id", nullable = false)
    private BillLineItem sourceBillLine;
    @Column(name = "line_number", nullable = false)
    private int lineNumber;
    @Column(nullable = false, length = 500)
    private String description;
    @Column(name = "net_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal netAmount;
    public Long getId() { return id; }
    public SupplierCreditNote getCreditNote() { return creditNote; }
    public void setCreditNote(SupplierCreditNote creditNote) { this.creditNote = creditNote; }
    public BillLineItem getSourceBillLine() { return sourceBillLine; }
    public void setSourceBillLine(BillLineItem sourceBillLine) { this.sourceBillLine = sourceBillLine; }
    public int getLineNumber() { return lineNumber; }
    public void setLineNumber(int lineNumber) { this.lineNumber = lineNumber; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public BigDecimal getNetAmount() { return netAmount; }
    public void setNetAmount(BigDecimal netAmount) { this.netAmount = netAmount; }
}
