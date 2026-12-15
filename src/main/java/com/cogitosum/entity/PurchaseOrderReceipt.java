package com.cogitosum.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "purchase_order_receipts")
public class PurchaseOrderReceipt implements CompanyOwned {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false, updatable = false)
    private Company company;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "purchase_order_id", nullable = false)
    private PurchaseOrder purchaseOrder;
    @Column(name = "receipt_date", nullable = false)
    private LocalDate receiptDate;
    @Column(length = 120)
    private String reference;
    @Column(nullable = false, length = 16)
    private String status = "RECEIVED";
    @OneToMany(mappedBy = "receipt", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    private List<PurchaseOrderReceiptLine> lines = new ArrayList<>();
    public Long getId() { return id; }
    @Override public Company getCompany() { return company; }
    @Override public void setCompany(Company value) { company = value; }
    public PurchaseOrder getPurchaseOrder() { return purchaseOrder; }
    public void setPurchaseOrder(PurchaseOrder value) { purchaseOrder = value; }
    public LocalDate getReceiptDate() { return receiptDate; }
    public void setReceiptDate(LocalDate value) { receiptDate = value; }
    public String getReference() { return reference; }
    public void setReference(String value) { reference = value; }
    public String getStatus() { return status; }
    public void setStatus(String value) { status = value; }
    public List<PurchaseOrderReceiptLine> getLines() { return lines; }
    public void setLines(List<PurchaseOrderReceiptLine> value) { lines = value; }
}
