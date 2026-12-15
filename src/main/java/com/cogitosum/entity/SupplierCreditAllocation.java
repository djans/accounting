package com.cogitosum.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "supplier_credit_allocations")
public class SupplierCreditAllocation implements CompanyOwned {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "company_id", nullable = false, updatable = false)
    private Company company;
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "credit_note_id", nullable = false)
    private SupplierCreditNote creditNote;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "target_bill_id", nullable = false)
    private Bill targetBill;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;
    @Column(name = "allocation_date", nullable = false)
    private LocalDate allocationDate;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    @PrePersist void onCreate() { createdAt = LocalDateTime.now(); }
    @Override public Company getCompany() { return company; }
    @Override public void setCompany(Company value) { company = value; }
    public Long getId() { return id; }
    public SupplierCreditNote getCreditNote() { return creditNote; }
    public void setCreditNote(SupplierCreditNote value) { creditNote = value; }
    public Bill getTargetBill() { return targetBill; }
    public void setTargetBill(Bill value) { targetBill = value; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal value) { amount = value; }
    public LocalDate getAllocationDate() { return allocationDate; }
    public void setAllocationDate(LocalDate value) { allocationDate = value; }
}
