package com.cogitosum.dto;

import java.math.BigDecimal;

public class JournalEntryDTO {
    private Long accountId;
    private JournalReferenceDTO account;
    private String accountNumber;
    private String accountName;
    private Long customerId;
    private JournalReferenceDTO customer;
    private String customerName;
    private Long vendorId;
    private JournalReferenceDTO vendor;
    private String vendorName;
    private Long taxAgencyId;
    private JournalReferenceDTO taxAgency;
    private String taxAgencyName;
    private Long taxItemId;
    private JournalReferenceDTO taxItem;
    private String taxItemCode;
    private BigDecimal debit;
    private BigDecimal credit;
    private String description;
    private Integer lineNumber;

    // Getters and Setters
    public Long getAccountId() {
        return accountId;
    }

    public void setAccountId(Long accountId) {
        this.accountId = accountId;
    }

    public JournalReferenceDTO getAccount() {
        return account;
    }

    public void setAccount(JournalReferenceDTO account) {
        this.account = account;
    }

    public String getAccountNumber() {
        return accountNumber;
    }

    public void setAccountNumber(String accountNumber) {
        this.accountNumber = accountNumber;
    }

    public String getAccountName() {
        return accountName;
    }

    public void setAccountName(String accountName) {
        this.accountName = accountName;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public void setCustomerId(Long customerId) {
        this.customerId = customerId;
    }

    public JournalReferenceDTO getCustomer() {
        return customer;
    }

    public void setCustomer(JournalReferenceDTO customer) {
        this.customer = customer;
    }

    public String getCustomerName() {
        return customerName;
    }

    public void setCustomerName(String customerName) {
        this.customerName = customerName;
    }

    public Long getVendorId() {
        return vendorId;
    }

    public void setVendorId(Long vendorId) {
        this.vendorId = vendorId;
    }

    public JournalReferenceDTO getVendor() {
        return vendor;
    }

    public void setVendor(JournalReferenceDTO vendor) {
        this.vendor = vendor;
    }

    public String getVendorName() {
        return vendorName;
    }

    public void setVendorName(String vendorName) {
        this.vendorName = vendorName;
    }

    public Long getTaxAgencyId() {
        return taxAgencyId;
    }

    public void setTaxAgencyId(Long taxAgencyId) {
        this.taxAgencyId = taxAgencyId;
    }

    public JournalReferenceDTO getTaxAgency() {
        return taxAgency;
    }

    public void setTaxAgency(JournalReferenceDTO taxAgency) {
        this.taxAgency = taxAgency;
    }

    public String getTaxAgencyName() {
        return taxAgencyName;
    }

    public void setTaxAgencyName(String taxAgencyName) {
        this.taxAgencyName = taxAgencyName;
    }

    public Long getTaxItemId() {
        return taxItemId;
    }

    public void setTaxItemId(Long taxItemId) {
        this.taxItemId = taxItemId;
    }

    public JournalReferenceDTO getTaxItem() {
        return taxItem;
    }

    public void setTaxItem(JournalReferenceDTO taxItem) {
        this.taxItem = taxItem;
    }

    public String getTaxItemCode() {
        return taxItemCode;
    }

    public void setTaxItemCode(String taxItemCode) {
        this.taxItemCode = taxItemCode;
    }

    public BigDecimal getDebit() {
        return debit;
    }

    public void setDebit(BigDecimal debit) {
        this.debit = debit;
    }

    public BigDecimal getCredit() {
        return credit;
    }

    public void setCredit(BigDecimal credit) {
        this.credit = credit;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Integer getLineNumber() {
        return lineNumber;
    }

    public void setLineNumber(Integer lineNumber) {
        this.lineNumber = lineNumber;
    }
}
