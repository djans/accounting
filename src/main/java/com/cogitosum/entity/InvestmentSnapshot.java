package com.cogitosum.entity;

import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "investment_snapshots",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_investment_snapshots_institution_date",
                columnNames = {"company_id", "institution_id", "snapshot_date"}))
public class InvestmentSnapshot implements CompanyOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false, updatable = false)
    private Company company;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "institution_id", nullable = false, updatable = false)
    private InvestmentInstitution institution;

    @Column(name = "snapshot_date", nullable = false)
    private LocalDate snapshotDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "snapshot_source", nullable = false, length = 12)
    private Source source;

    @Column(name = "source_filename", length = 255)
    private String sourceFilename;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @OneToMany(mappedBy = "snapshot", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<InvestmentPosition> positions = new ArrayList<>();

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }

    public void addPosition(InvestmentPosition position) {
        positions.add(position);
        position.setSnapshot(this);
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    @Override
    public Company getCompany() { return company; }
    @Override
    public void setCompany(Company company) { this.company = company; }
    public InvestmentInstitution getInstitution() { return institution; }
    public void setInstitution(InvestmentInstitution institution) { this.institution = institution; }
    public LocalDate getSnapshotDate() { return snapshotDate; }
    public void setSnapshotDate(LocalDate snapshotDate) { this.snapshotDate = snapshotDate; }
    public Source getSource() { return source; }
    public void setSource(Source source) { this.source = source; }
    public String getSourceFilename() { return sourceFilename; }
    public void setSourceFilename(String sourceFilename) { this.sourceFilename = sourceFilename; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public List<InvestmentPosition> getPositions() { return positions; }
    public void setPositions(List<InvestmentPosition> positions) { this.positions = positions; }

    public enum Source {
        MANUAL,
        CSV
    }
}
