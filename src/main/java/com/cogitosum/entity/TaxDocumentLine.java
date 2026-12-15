package com.cogitosum.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigDecimal;

@Entity
@Table(name = "tax_document_lines", uniqueConstraints = {
        @UniqueConstraint(name = "uk_tax_document_invoice_item",
                columnNames = {"invoice_id", "tax_item_code"}),
        @UniqueConstraint(name = "uk_tax_document_bill_item",
                columnNames = {"bill_id", "tax_item_code"}),
        @UniqueConstraint(name = "uk_tax_document_credit_note_item",
                columnNames = {"credit_note_id", "tax_item_code"}),
        @UniqueConstraint(name = "uk_tax_document_card_charge_item",
                columnNames = {"credit_card_charge_id", "tax_item_code"}),
        @UniqueConstraint(name = "uk_tax_document_cheque_expense_item",
                columnNames = {"cheque_expense_id", "tax_item_code"})
})
public class TaxDocumentLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false, updatable = false)
    private Company company;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "invoice_id")
    private Invoice invoice;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "bill_id")
    private Bill bill;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "credit_note_id")
    private CreditNote creditNote;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "credit_card_charge_id")
    private CreditCardCharge creditCardCharge;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cheque_expense_id")
    private ChequeExpense chequeExpense;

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

    @Column(name = "sales_tax", nullable = false)
    private boolean salesTax;

    @Column(name = "taxable_base", nullable = false, precision = 19, scale = 2)
    private BigDecimal taxableBase;

    @Column(name = "tax_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal taxAmount;

    public Long getId() { return id; }
    public Company getCompany() { return company; }
    public void setCompany(Company company) { this.company = company; }
    public Invoice getInvoice() { return invoice; }
    public void setInvoice(Invoice invoice) { this.invoice = invoice; }
    public Bill getBill() { return bill; }
    public void setBill(Bill bill) { this.bill = bill; }
    public CreditNote getCreditNote() { return creditNote; }
    public void setCreditNote(CreditNote creditNote) { this.creditNote = creditNote; }
    public CreditCardCharge getCreditCardCharge() { return creditCardCharge; }
    public void setCreditCardCharge(CreditCardCharge creditCardCharge) {
        this.creditCardCharge = creditCardCharge;
    }
    public ChequeExpense getChequeExpense() { return chequeExpense; }
    public void setChequeExpense(ChequeExpense chequeExpense) { this.chequeExpense = chequeExpense; }
    public TaxItem getTaxItem() { return taxItem; }
    public void setTaxItem(TaxItem taxItem) { this.taxItem = taxItem; }
    public String getTaxItemCode() { return taxItemCode; }
    public void setTaxItemCode(String taxItemCode) { this.taxItemCode = taxItemCode; }
    public String getTaxItemName() { return taxItemName; }
    public void setTaxItemName(String taxItemName) { this.taxItemName = taxItemName; }
    public BigDecimal getTaxRate() { return taxRate; }
    public void setTaxRate(BigDecimal taxRate) { this.taxRate = taxRate; }
    public String getAgencyCode() { return agencyCode; }
    public void setAgencyCode(String agencyCode) { this.agencyCode = agencyCode; }
    public String getAgencyName() { return agencyName; }
    public void setAgencyName(String agencyName) { this.agencyName = agencyName; }
    public String getPayableAccountNumber() { return payableAccountNumber; }
    public void setPayableAccountNumber(String payableAccountNumber) {
        this.payableAccountNumber = payableAccountNumber;
    }
    public String getItcAccountNumber() { return itcAccountNumber; }
    public void setItcAccountNumber(String itcAccountNumber) { this.itcAccountNumber = itcAccountNumber; }
    public String getSalesReturnLine() { return salesReturnLine; }
    public void setSalesReturnLine(String salesReturnLine) { this.salesReturnLine = salesReturnLine; }
    public String getPurchaseReturnLine() { return purchaseReturnLine; }
    public void setPurchaseReturnLine(String purchaseReturnLine) { this.purchaseReturnLine = purchaseReturnLine; }
    public boolean isSalesTax() { return salesTax; }
    public void setSalesTax(boolean salesTax) { this.salesTax = salesTax; }
    public BigDecimal getTaxableBase() { return taxableBase; }
    public void setTaxableBase(BigDecimal taxableBase) { this.taxableBase = taxableBase; }
    public BigDecimal getTaxAmount() { return taxAmount; }
    public void setTaxAmount(BigDecimal taxAmount) { this.taxAmount = taxAmount; }
}
