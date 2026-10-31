package com.cogitosum.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "investment_institutions",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_investment_institutions_company_account",
                columnNames = {"company_id", "account_number"}))
public class InvestmentInstitution implements CompanyOwned {

    @Setter
    @Getter
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false, updatable = false)
    private Company company;

    @Setter
    @Getter
    @Column(nullable = false, length = 160)
    private String name;

    @Setter
    @Getter
    @Column(name = "account_number", nullable = false, length = 80)
    private String accountNumber;

    @Setter
    @Getter
    @Column(nullable = false, length = 3)
    private String currency;

    @Setter
    @Getter
    @Column(length = 1000)
    private String address;

    @Setter
    @Getter
    @Enumerated(EnumType.STRING)
    @Column(name = "institution_type", nullable = false, length = 24)
    private InvestmentInstitutionType type;

    @Getter
    @Column(nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }

    @Override
    public Company getCompany() { return company; }
    @Override
    public void setCompany(Company company) { this.company = company; }

}
