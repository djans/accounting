package com.cogitosum.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "sales_quote_tax_lines", uniqueConstraints =
        @UniqueConstraint(name = "uk_sales_quote_tax_item", columnNames = {"quote_id", "tax_item_code"}))
public class SalesQuoteTaxLine {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "quote_id", nullable = false)
    private SalesQuote quote;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tax_item_id")
    private TaxItem taxItem;
    @Column(name = "tax_item_code", nullable = false, length = 40)
    private String taxItemCode;
    @Column(name = "tax_item_name", nullable = false, length = 255)
    private String taxItemName;
    @Column(name = "tax_rate", nullable = false, precision = 7, scale = 5)
    private BigDecimal taxRate;
    @Column(name = "agency_code", nullable = false, length = 40)
    private String agencyCode;
    @Column(name = "agency_name", nullable = false, length = 255)
    private String agencyName;
    @Column(name = "payable_account_number", length = 40)
    private String payableAccountNumber;
    @Column(name = "itc_account_number", length = 40)
    private String itcAccountNumber;
    @Column(name = "sales_return_line", length = 20)
    private String salesReturnLine;
    @Column(name = "purchase_return_line", length = 20)
    private String purchaseReturnLine;
    @Column(name = "taxable_base", nullable = false, precision = 19, scale = 2)
    private BigDecimal taxableBase;
    @Column(name = "tax_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal taxAmount;

    public Long getId() { return id; }
    public SalesQuote getQuote() { return quote; }
    public void setQuote(SalesQuote quote) { this.quote = quote; }
    public TaxItem getTaxItem() { return taxItem; }
    public void setTaxItem(TaxItem taxItem) { this.taxItem = taxItem; }
    public String getTaxItemCode() { return taxItemCode; }
    public void setTaxItemCode(String value) { taxItemCode = value; }
    public String getTaxItemName() { return taxItemName; }
    public void setTaxItemName(String value) { taxItemName = value; }
    public BigDecimal getTaxRate() { return taxRate; }
    public void setTaxRate(BigDecimal value) { taxRate = value; }
    public String getAgencyCode() { return agencyCode; }
    public void setAgencyCode(String value) { agencyCode = value; }
    public String getAgencyName() { return agencyName; }
    public void setAgencyName(String value) { agencyName = value; }
    public String getPayableAccountNumber() { return payableAccountNumber; }
    public void setPayableAccountNumber(String value) { payableAccountNumber = value; }
    public String getItcAccountNumber() { return itcAccountNumber; }
    public void setItcAccountNumber(String value) { itcAccountNumber = value; }
    public String getSalesReturnLine() { return salesReturnLine; }
    public void setSalesReturnLine(String value) { salesReturnLine = value; }
    public String getPurchaseReturnLine() { return purchaseReturnLine; }
    public void setPurchaseReturnLine(String value) { purchaseReturnLine = value; }
    public BigDecimal getTaxableBase() { return taxableBase; }
    public void setTaxableBase(BigDecimal value) { taxableBase = value; }
    public BigDecimal getTaxAmount() { return taxAmount; }
    public void setTaxAmount(BigDecimal value) { taxAmount = value; }
}
