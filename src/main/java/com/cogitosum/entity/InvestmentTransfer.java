package com.cogitosum.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "investment_transfers")
public class InvestmentTransfer implements CompanyOwned {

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
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "from_institution_id", nullable = false, updatable = false)
    private InvestmentInstitution fromInstitution;

    @Setter
    @Getter
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "to_institution_id", nullable = false, updatable = false)
    private InvestmentInstitution toInstitution;

    @Setter
    @Getter
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Setter
    @Getter
    @Column(name = "transfer_date", nullable = false)
    private LocalDate transferDate;

    @Setter
    @Getter
    @Column(length = 64)
    private String symbol;

    @Setter
    @Getter
    @Column(precision = 24, scale = 8)
    private BigDecimal quantity;

    @Setter
    @Getter
    @Column(length = 1000)
    private String notes;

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
