package com.cogitosum.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "purchase_orders", uniqueConstraints = @UniqueConstraint(
        name = "uk_purchase_orders_company_number", columnNames = {"company_id", "order_number"}))
public class PurchaseOrder implements CompanyOwned {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false, updatable = false)
    private Company company;
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "vendor_id", nullable = false)
    private Vendor vendor;
    @Column(name = "order_number", nullable = false, length = 100)
    private String orderNumber;
    @Column(name = "order_date", nullable = false)
    private LocalDate orderDate;
    @Column(name = "tax_regime", nullable = false, length = 30)
    private String taxRegime;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private PurchaseOrderStatus status = PurchaseOrderStatus.DRAFT;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal subtotal = BigDecimal.ZERO;
    @Column(name = "total_tax", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalTax = BigDecimal.ZERO;
    @Column(name = "total_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalAmount = BigDecimal.ZERO;
    @Column(length = 1000)
    private String notes;
    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;
    @OneToMany(mappedBy = "purchaseOrder", cascade = CascadeType.ALL, orphanRemoval = true,
            fetch = FetchType.EAGER)
    @OrderBy("lineNumber ASC")
    private List<PurchaseOrderLine> lines = new ArrayList<>();

    @PrePersist
    void onCreate() {
        if (status == null) status = PurchaseOrderStatus.DRAFT;
    }

    public Long getId() { return id; }
    @Override public Company getCompany() { return company; }
    @Override public void setCompany(Company value) { company = value; }
    public Vendor getVendor() { return vendor; }
    public void setVendor(Vendor value) { vendor = value; }
    public String getOrderNumber() { return orderNumber; }
    public void setOrderNumber(String value) { orderNumber = value; }
    public LocalDate getOrderDate() { return orderDate; }
    public void setOrderDate(LocalDate value) { orderDate = value; }
    public String getTaxRegime() { return taxRegime; }
    public void setTaxRegime(String value) { taxRegime = value; }
    public PurchaseOrderStatus getStatus() { return status; }
    public void setStatus(PurchaseOrderStatus value) { status = value; }
    public BigDecimal getSubtotal() { return subtotal; }
    public void setSubtotal(BigDecimal value) { subtotal = value; }
    public BigDecimal getTotalTax() { return totalTax; }
    public void setTotalTax(BigDecimal value) { totalTax = value; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public void setTotalAmount(BigDecimal value) { totalAmount = value; }
    public String getNotes() { return notes; }
    public void setNotes(String value) { notes = value; }
    public LocalDateTime getCancelledAt() { return cancelledAt; }
    public void setCancelledAt(LocalDateTime value) { cancelledAt = value; }
    public List<PurchaseOrderLine> getLines() { return lines; }
    public void setLines(List<PurchaseOrderLine> value) { lines = value; }
}
