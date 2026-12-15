package com.cogitosum.service;

import com.cogitosum.entity.FiscalYear;
import com.cogitosum.entity.FiscalYearStatus;
import com.cogitosum.entity.Company;
import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.repository.CompanyRepository;
import com.cogitosum.repository.FiscalYearAuditEventRepository;
import com.cogitosum.repository.FiscalYearRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FiscalYearServiceTest {

    @Test
    void rejectsInvalidDateRanges() {
        FiscalYearRepository repository = mock(FiscalYearRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        when(companyContext.requireCompanyId()).thenReturn(1L);
        FiscalYearService service = service(repository, companyContext);
        FiscalYear fiscalYear = fiscalYear("2025-12-31", "2025-01-01");

        assertThrows(IllegalArgumentException.class, () -> service.createFiscalYear(fiscalYear));
    }

    @Test
    void rejectsOverlappingFiscalYears() {
        FiscalYearRepository repository = mock(FiscalYearRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        when(companyContext.requireCompanyId()).thenReturn(1L);
        when(repository.findAllByCompanyId(1L)).thenReturn(List.of(
                fiscalYear("2025-01-01", "2025-12-31")));
        FiscalYearService service = service(repository, companyContext);

        assertThrows(IllegalArgumentException.class,
                () -> service.createFiscalYear(fiscalYear("2025-12-31", "2026-12-30")));
    }

    @Test
    void createsOnlyServerControlledOpenFiscalYears() {
        FiscalYearRepository repository = mock(FiscalYearRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        Company company = new Company();
        company.setId(1L);
        CompanyRepository companies = mock(CompanyRepository.class);
        when(companyContext.requireCompanyId()).thenReturn(1L);
        when(companies.findLockedById(1L)).thenReturn(Optional.of(company));
        when(repository.findAllByCompanyId(1L)).thenReturn(List.of());
        when(repository.save(org.mockito.ArgumentMatchers.any(FiscalYear.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        FiscalYearService service = service(repository, companyContext, companies,
                mock(GeneralJournalRepository.class), mock(FiscalYearAuditEventRepository.class));
        FiscalYear request = fiscalYear("2025-01-01", "2025-12-31");
        request.setId(999L);
        request.setStatus(FiscalYearStatus.CLOSED);
        request.setClosedBy("caller");
        request.setClosedDate(LocalDate.of(2026, 1, 1));
        request.setNetIncome(java.math.BigDecimal.TEN);
        request.setClosingJournal(new GeneralJournal());

        FiscalYear created = service.createFiscalYear(request);

        assertTrue(created.getId() == null);
        assertTrue(created.getStatus() == FiscalYearStatus.OPEN);
        assertTrue(created.getClosedBy() == null);
        assertTrue(created.getClosedDate() == null);
        assertTrue(created.getNetIncome() == null);
        assertTrue(created.getClosingJournal() == null);
        assertTrue(created.getCompany() == company);
    }

    @Test
    void locksOnlyDatesInsideClosedFiscalYearIncludingBothBoundaries() {
        FiscalYearRepository repository = mock(FiscalYearRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        when(companyContext.requireCompanyId()).thenReturn(1L);
        FiscalYear closed = fiscalYear("2025-01-01", "2025-12-31");
        closed.setStatus(FiscalYearStatus.CLOSED);
        when(repository.findByCompanyIdAndStatus(1L, FiscalYearStatus.CLOSED)).thenReturn(List.of(closed));
        FiscalYearService service = service(repository, companyContext);

        assertTrue(service.isLocked(LocalDate.of(2025, 1, 1)));
        assertTrue(service.isLocked(LocalDate.of(2025, 12, 31)));
        assertFalse(service.isLocked(LocalDate.of(2024, 12, 31)));
        assertFalse(service.isLocked(LocalDate.of(2026, 1, 1)));
    }

    @Test
    void openFiscalYearsDoNotLockPostingDates() {
        FiscalYearRepository repository = mock(FiscalYearRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        when(companyContext.requireCompanyId()).thenReturn(1L);
        when(repository.findByCompanyIdAndStatus(1L, FiscalYearStatus.CLOSED)).thenReturn(List.of());

        assertFalse(service(repository, companyContext).isLocked(LocalDate.of(2025, 6, 1)));
    }

    @Test
    void openYearCoverageIncludesItsBoundariesAndExcludesOtherDates() {
        FiscalYearRepository repository = mock(FiscalYearRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        when(companyContext.requireCompanyId()).thenReturn(1L);
        FiscalYear open = fiscalYear("2025-01-01", "2025-12-31");
        when(repository.findByCompanyIdAndStatus(1L, FiscalYearStatus.OPEN)).thenReturn(List.of(open));
        FiscalYearService service = service(repository, companyContext);

        assertTrue(service.isInOpenFiscalYear(LocalDate.of(2025, 1, 1)));
        assertTrue(service.isInOpenFiscalYear(LocalDate.of(2025, 12, 31)));
        assertFalse(service.isInOpenFiscalYear(LocalDate.of(2024, 12, 31)));
        assertFalse(service.isInOpenFiscalYear(LocalDate.of(2026, 1, 1)));
        assertFalse(service.isInOpenFiscalYear(LocalDate.of(2030, 6, 15)));
    }

    @Test
    void openYearCoverageIsFalseWhenTheCompanyHasNoConfiguredYears() {
        FiscalYearRepository repository = mock(FiscalYearRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        when(companyContext.requireCompanyId()).thenReturn(1L);
        when(repository.findByCompanyIdAndStatus(1L, FiscalYearStatus.OPEN)).thenReturn(List.of());

        assertFalse(service(repository, companyContext).isInOpenFiscalYear(LocalDate.of(2025, 6, 15)));
    }

    @Test
    void refusesDeletingClosedFiscalYearsButAllowsDeletingOpenYears() {
        FiscalYearRepository repository = mock(FiscalYearRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        when(companyContext.requireCompanyId()).thenReturn(1L);
        FiscalYear closed = fiscalYear("2025-01-01", "2025-12-31");
        closed.setStatus(FiscalYearStatus.CLOSED);
        when(repository.findLockedByIdAndCompanyId(1L, 1L)).thenReturn(java.util.Optional.of(closed));
        FiscalYear open = fiscalYear("2026-01-01", "2026-12-31");
        open.setId(2L);
        when(repository.findLockedByIdAndCompanyId(2L, 1L)).thenReturn(java.util.Optional.of(open));
        FiscalYearService service = service(repository, companyContext);

        assertThrows(IllegalStateException.class, () -> service.deleteFiscalYear(1L));
        service.deleteFiscalYear(2L);

        verify(repository, never()).delete(closed);
        verify(repository).delete(open);
    }

    @Test
    void refusesDeletingOpenFiscalYearWithJournalActivity() {
        FiscalYearRepository repository = mock(FiscalYearRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        GeneralJournalRepository journals = mock(GeneralJournalRepository.class);
        FiscalYear open = fiscalYear("2026-01-01", "2026-12-31");
        open.setId(2L);
        when(companyContext.requireCompanyId()).thenReturn(1L);
        when(repository.findLockedByIdAndCompanyId(2L, 1L)).thenReturn(Optional.of(open));
        when(journals.existsByCompanyIdAndJournalDateBetween(
                1L, open.getStartDate(), open.getEndDate())).thenReturn(true);
        FiscalYearService service = service(repository, companyContext, mock(CompanyRepository.class),
                journals, mock(FiscalYearAuditEventRepository.class));

        assertThrows(IllegalStateException.class, () -> service.deleteFiscalYear(2L));

        verify(repository, never()).delete(open);
    }

    @Test
    void refusesDeletingOpenFiscalYearWithRetainedCloseHistory() {
        FiscalYearRepository repository = mock(FiscalYearRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        FiscalYearAuditEventRepository auditEvents = mock(FiscalYearAuditEventRepository.class);
        FiscalYear open = fiscalYear("2026-01-01", "2026-12-31");
        open.setId(2L);
        when(companyContext.requireCompanyId()).thenReturn(1L);
        when(repository.findLockedByIdAndCompanyId(2L, 1L)).thenReturn(Optional.of(open));
        when(auditEvents.existsByFiscalYearIdAndCompanyId(2L, 1L)).thenReturn(true);
        FiscalYearService service = service(repository, companyContext, mock(CompanyRepository.class),
                mock(GeneralJournalRepository.class), auditEvents);

        assertThrows(IllegalStateException.class, () -> service.deleteFiscalYear(2L));

        verify(repository, never()).delete(open);
    }

    @Test
    void locksOpenFiscalYearDuringPostingValidation() {
        FiscalYearRepository repository = mock(FiscalYearRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        LocalDate date = LocalDate.of(2025, 6, 15);
        when(companyContext.requireCompanyId()).thenReturn(1L);
        when(repository.findLockedByCompanyIdAndStatusCoveringDate(
                1L, FiscalYearStatus.OPEN, date)).thenReturn(Optional.of(fiscalYear("2025-01-01", "2025-12-31")));
        FiscalYearService service = service(repository, companyContext);

        assertTrue(service.lockOpenFiscalYearForPosting(date));
    }

    private FiscalYearService service(FiscalYearRepository repository, CurrentCompanyContext companyContext) {
        CompanyRepository companies = mock(CompanyRepository.class);
        Company company = new Company();
        company.setId(1L);
        when(companies.findLockedById(1L)).thenReturn(Optional.of(company));
        return service(repository, companyContext, companies,
                mock(GeneralJournalRepository.class), mock(FiscalYearAuditEventRepository.class));
    }

    private FiscalYearService service(FiscalYearRepository repository, CurrentCompanyContext companyContext,
                                      CompanyRepository companies, GeneralJournalRepository journals,
                                      FiscalYearAuditEventRepository auditEvents) {
        FiscalYearService service = new FiscalYearService();
        org.springframework.test.util.ReflectionTestUtils.setField(service, "fiscalYearRepository", repository);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "companyRepository", companies);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "generalJournalRepository", journals);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "fiscalYearAuditEventRepository",
                auditEvents);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "companyContext", companyContext);
        return service;
    }

    private FiscalYear fiscalYear(String start, String end) {
        FiscalYear fiscalYear = new FiscalYear();
        fiscalYear.setLabel(start);
        fiscalYear.setStartDate(LocalDate.parse(start));
        fiscalYear.setEndDate(LocalDate.parse(end));
        return fiscalYear;
    }
}
