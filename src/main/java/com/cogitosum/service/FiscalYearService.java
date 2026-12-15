package com.cogitosum.service;

import com.cogitosum.entity.FiscalYear;
import com.cogitosum.entity.FiscalYearStatus;
import com.cogitosum.repository.CompanyRepository;
import com.cogitosum.repository.FiscalYearAuditEventRepository;
import com.cogitosum.repository.FiscalYearRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Service
public class FiscalYearService {

    @Autowired
    private FiscalYearRepository fiscalYearRepository;

    @Autowired
    private CompanyRepository companyRepository;

    @Autowired
    private GeneralJournalRepository generalJournalRepository;

    @Autowired
    private FiscalYearAuditEventRepository fiscalYearAuditEventRepository;

    @Autowired
    private CurrentCompanyContext companyContext;

    @Transactional
    public FiscalYear createFiscalYear(FiscalYear fiscalYear) {
        if (fiscalYear == null) {
            throw new IllegalArgumentException("A fiscal year is required");
        }
        return createFiscalYear(fiscalYear.getLabel(), fiscalYear.getStartDate(), fiscalYear.getEndDate());
    }

    @Transactional
    public FiscalYear createFiscalYear(String label, LocalDate start, LocalDate end) {
        if (label == null || label.isBlank()) {
            throw new IllegalArgumentException("A fiscal year label is required");
        }
        if (start == null || end == null || start.isAfter(end)) {
            throw new IllegalArgumentException("A valid fiscal year date range is required");
        }
        Long companyId = companyContext.requireCompanyId();
        var company = companyRepository.findLockedById(companyId)
                .orElseThrow(() -> new IllegalStateException("The selected company no longer exists"));
        boolean overlaps = fiscalYearRepository.findAllByCompanyId(companyId).stream()
                .anyMatch(existing -> !end.isBefore(existing.getStartDate())
                        && !start.isAfter(existing.getEndDate()));
        if (overlaps) {
            throw new IllegalArgumentException("Fiscal year dates cannot overlap another fiscal year");
        }
        FiscalYear fiscalYear = new FiscalYear();
        fiscalYear.setLabel(label.trim());
        fiscalYear.setStartDate(start);
        fiscalYear.setEndDate(end);
        fiscalYear.setStatus(FiscalYearStatus.OPEN);
        fiscalYear.setCompany(company);
        return fiscalYearRepository.save(fiscalYear);
    }

    public Optional<FiscalYear> getById(Long id) {
        return fiscalYearRepository.findByIdAndCompanyId(id, companyContext.requireCompanyId());
    }

    public List<FiscalYear> getAll() {
        return fiscalYearRepository.findAllByCompanyId(companyContext.requireCompanyId());
    }

    /**
     * A date is locked when it falls within a fiscal year that has been CLOSED.
     * Used to reject postings into a closed period.
     */
    public boolean isLocked(LocalDate date) {
        if (date == null) return false;
        return fiscalYearRepository.findByCompanyIdAndStatus(companyContext.requireCompanyId(), FiscalYearStatus.CLOSED).stream()
            .anyMatch(fy -> fy.covers(date));
    }

    public boolean isInOpenFiscalYear(LocalDate date) {
        if (date == null) {
            return false;
        }
        return fiscalYearRepository.findByCompanyIdAndStatus(
                        companyContext.requireCompanyId(), FiscalYearStatus.OPEN)
                .stream()
                .anyMatch(fiscalYear -> fiscalYear.covers(date));
    }

    public boolean lockOpenFiscalYearForPosting(LocalDate date) {
        if (date == null) {
            return false;
        }
        return fiscalYearRepository.findLockedByCompanyIdAndStatusCoveringDate(
                companyContext.requireCompanyId(), FiscalYearStatus.OPEN, date).isPresent();
    }

    public List<com.cogitosum.entity.FiscalYearAuditEvent> getAuditHistory(Long fiscalYearId) {
        Long companyId = companyContext.requireCompanyId();
        if (fiscalYearRepository.findByIdAndCompanyId(fiscalYearId, companyId).isEmpty()) {
            throw new IllegalArgumentException("Fiscal year not found: " + fiscalYearId);
        }
        return fiscalYearAuditEventRepository
                .findByFiscalYearIdAndCompanyIdOrderByOccurredAtDescIdDesc(fiscalYearId, companyId);
    }

    @Transactional
    public void deleteFiscalYear(Long id) {
        fiscalYearRepository.findLockedByIdAndCompanyId(id, companyContext.requireCompanyId())
                .ifPresent(fiscalYear -> {
                    if (fiscalYear.getStatus() == FiscalYearStatus.CLOSED
                            || fiscalYear.getClosingJournal() != null) {
                        throw new IllegalStateException("A closed fiscal year cannot be deleted; reopen it first");
                    }
                    if (generalJournalRepository.existsByCompanyIdAndJournalDateBetween(
                            companyContext.requireCompanyId(),
                            fiscalYear.getStartDate(), fiscalYear.getEndDate())) {
                        throw new IllegalStateException(
                                "A fiscal year with journal activity cannot be deleted");
                    }
                    if (fiscalYearAuditEventRepository.existsByFiscalYearIdAndCompanyId(
                            fiscalYear.getId(), companyContext.requireCompanyId())) {
                        throw new IllegalStateException(
                                "A fiscal year with close history cannot be deleted");
                    }
                    fiscalYearRepository.delete(fiscalYear);
                });
    }
}
