package com.cogitosum.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "investment_institutions",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_investment_institutions_company_account",
                columnNames = {"company_id", "account_number"}))
public class InvestmentInstitution implements CompanyOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false, updatable = false)
    private Company company;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(name = "account_number", nullable = false, length = 80)
    private String accountNumber;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(length = 1000)
    private String address;

    @Enumerated(EnumType.STRING)
    @Column(name = "institution_type", nullable = false, length = 24)
    private InvestmentInstitutionType type;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    @Override
    public Company getCompany() { return company; }
    @Override
    public void setCompany(Company company) { this.company = company; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getAccountNumber() { return accountNumber; }
    public void setAccountNumber(String accountNumber) { this.accountNumber = accountNumber; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public InvestmentInstitutionType getType() { return type; }
    public void setType(InvestmentInstitutionType type) { this.type = type; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
