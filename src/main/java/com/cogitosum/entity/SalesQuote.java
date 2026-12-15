package com.cogitosum.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "sales_quotes", uniqueConstraints = {
        @UniqueConstraint(name = "uk_sales_quotes_company_number", columnNames = {"company_id", "quote_number"}),
        @UniqueConstraint(name = "uk_sales_quotes_converted_invoice", columnNames = {"converted_invoice_id"})
})
public class SalesQuote implements CompanyOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false, updatable = false)
    private Company company;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @Column(name = "quote_number", nullable = false, length = 80)
    private String quoteNumber;

    @Column(name = "quote_date", nullable = false)
    private LocalDate quoteDate;

    @Column(name = "valid_until", nullable = false)
    private LocalDate validUntil;

    @Column(name = "payment_terms_days", nullable = false)
    private int paymentTermsDays = 30;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SalesQuoteStatus status = SalesQuoteStatus.DRAFT;

    @Column(name = "tax_regime", length = 30)
    private String taxRegime;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal subtotal = BigDecimal.ZERO;

    @Column(name = "gst_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal gstAmount = BigDecimal.ZERO;

    @Column(name = "hst_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal hstAmount = BigDecimal.ZERO;

    @Column(name = "qst_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal qstAmount = BigDecimal.ZERO;

    @Column(name = "other_tax_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal otherTaxAmount = BigDecimal.ZERO;

    @Column(name = "total_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalAmount = BigDecimal.ZERO;

    @Column(length = 1000)
    private String notes;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "converted_invoice_id")
    private Invoice convertedInvoice;

    @OneToMany(mappedBy = "quote", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("lineNumber ASC")
    private List<SalesQuoteLine> lines = new ArrayList<>();

    @OneToMany(mappedBy = "quote", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("id ASC")
    private List<SalesQuoteTaxLine> taxLines = new ArrayList<>();

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    @Override public Company getCompany() { return company; }
    @Override public void setCompany(Company company) { this.company = company; }
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Customer getCustomer() { return customer; }
    public void setCustomer(Customer customer) { this.customer = customer; }
    public String getQuoteNumber() { return quoteNumber; }
    public void setQuoteNumber(String quoteNumber) { this.quoteNumber = quoteNumber; }
    public LocalDate getQuoteDate() { return quoteDate; }
    public void setQuoteDate(LocalDate quoteDate) { this.quoteDate = quoteDate; }
    public LocalDate getValidUntil() { return validUntil; }
    public void setValidUntil(LocalDate validUntil) { this.validUntil = validUntil; }
    public int getPaymentTermsDays() { return paymentTermsDays; }
    public void setPaymentTermsDays(int paymentTermsDays) { this.paymentTermsDays = paymentTermsDays; }
    public SalesQuoteStatus getStatus() { return status; }
    public void setStatus(SalesQuoteStatus status) { this.status = status; }
    public String getTaxRegime() { return taxRegime; }
    public void setTaxRegime(String taxRegime) { this.taxRegime = taxRegime; }
    public BigDecimal getSubtotal() { return subtotal; }
    public void setSubtotal(BigDecimal subtotal) { this.subtotal = subtotal; }
    public BigDecimal getGstAmount() { return gstAmount; }
    public void setGstAmount(BigDecimal gstAmount) { this.gstAmount = gstAmount; }
    public BigDecimal getHstAmount() { return hstAmount; }
    public void setHstAmount(BigDecimal hstAmount) { this.hstAmount = hstAmount; }
    public BigDecimal getQstAmount() { return qstAmount; }
    public void setQstAmount(BigDecimal qstAmount) { this.qstAmount = qstAmount; }
    public BigDecimal getOtherTaxAmount() { return otherTaxAmount; }
    public void setOtherTaxAmount(BigDecimal otherTaxAmount) { this.otherTaxAmount = otherTaxAmount; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public void setTotalAmount(BigDecimal totalAmount) { this.totalAmount = totalAmount; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public Invoice getConvertedInvoice() { return convertedInvoice; }
    public void setConvertedInvoice(Invoice convertedInvoice) { this.convertedInvoice = convertedInvoice; }
    public List<SalesQuoteLine> getLines() { return lines; }
    public void setLines(List<SalesQuoteLine> lines) { this.lines = lines == null ? new ArrayList<>() : lines; }
    public List<SalesQuoteTaxLine> getTaxLines() { return taxLines; }
    public void setTaxLines(List<SalesQuoteTaxLine> taxLines) {
        this.taxLines.clear();
        if (taxLines != null) this.taxLines.addAll(taxLines);
    }
}
