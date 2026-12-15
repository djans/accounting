package com.cogitosum.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "purchase_order_lines")
public class PurchaseOrderLine {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "purchase_order_id", nullable = false)
    private PurchaseOrder purchaseOrder;
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "expense_account_id")
    private ChartOfAccount expenseAccount;
    @Column(name = "line_number", nullable = false)
    private Integer lineNumber;
    @Column(nullable = false, length = 500)
    private String description;
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal quantity;
    @Column(name = "unit_price", nullable = false, precision = 19, scale = 2)
    private BigDecimal unitPrice;
    @Column(name = "line_total", nullable = false, precision = 19, scale = 2)
    private BigDecimal lineTotal;
    @OneToMany(mappedBy = "purchaseOrderLine", cascade = CascadeType.ALL, orphanRemoval = true,
            fetch = FetchType.EAGER)
    @OrderBy("id ASC")
    private List<PurchaseOrderTaxLine> taxLines = new ArrayList<>();

    public Long getId() { return id; }
    public PurchaseOrder getPurchaseOrder() { return purchaseOrder; }
    public void setPurchaseOrder(PurchaseOrder value) { purchaseOrder = value; }
    public ChartOfAccount getExpenseAccount() { return expenseAccount; }
    public void setExpenseAccount(ChartOfAccount value) { expenseAccount = value; }
    public Integer getLineNumber() { return lineNumber; }
    public void setLineNumber(Integer value) { lineNumber = value; }
    public String getDescription() { return description; }
    public void setDescription(String value) { description = value; }
    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal value) { quantity = value; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public void setUnitPrice(BigDecimal value) { unitPrice = value; }
    public BigDecimal getLineTotal() { return lineTotal; }
    public void setLineTotal(BigDecimal value) { lineTotal = value; }
    public List<PurchaseOrderTaxLine> getTaxLines() { return taxLines; }
    public void setTaxLines(List<PurchaseOrderTaxLine> value) { taxLines = value; }
}
