package com.cogitosum.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "purchase_order_bill_allocations")
public class PurchaseOrderBillAllocation implements CompanyOwned {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false, updatable = false)
    private Company company;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "purchase_order_id", nullable = false)
    private PurchaseOrder purchaseOrder;
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "purchase_order_line_id", nullable = false)
    private PurchaseOrderLine purchaseOrderLine;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bill_id", nullable = false)
    private Bill bill;
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "bill_line_item_id", nullable = false)
    private BillLineItem billLine;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal quantity;
    @Column(name = "net_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal netAmount;
    @Column(name = "tax_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal taxAmount;
    @Column(name = "total_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalAmount;
    public Long getId() { return id; }
    @Override public Company getCompany() { return company; }
    @Override public void setCompany(Company value) { company = value; }
    public PurchaseOrder getPurchaseOrder() { return purchaseOrder; }
    public void setPurchaseOrder(PurchaseOrder value) { purchaseOrder = value; }
    public PurchaseOrderLine getPurchaseOrderLine() { return purchaseOrderLine; }
    public void setPurchaseOrderLine(PurchaseOrderLine value) { purchaseOrderLine = value; }
    public Bill getBill() { return bill; }
    public void setBill(Bill value) { bill = value; }
    public BillLineItem getBillLine() { return billLine; }
    public void setBillLine(BillLineItem value) { billLine = value; }
    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal value) { quantity = value; }
    public BigDecimal getNetAmount() { return netAmount; }
    public void setNetAmount(BigDecimal value) { netAmount = value; }
    public BigDecimal getTaxAmount() { return taxAmount; }
    public void setTaxAmount(BigDecimal value) { taxAmount = value; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public void setTotalAmount(BigDecimal value) { totalAmount = value; }
}
