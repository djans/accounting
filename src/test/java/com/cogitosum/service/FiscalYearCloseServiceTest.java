package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.FiscalYearAuditEventRepository;
import com.cogitosum.repository.FiscalYearRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FiscalYearCloseServiceTest {

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void closesOnlyTheSelectedFiscalYearIncomeAndPostsAtItsEndDate() {
        authenticateAs("tester");
        FiscalYearRepository fiscalYears = mock(FiscalYearRepository.class);
        FiscalYearAuditEventRepository auditEvents = mock(FiscalYearAuditEventRepository.class);
        ChartOfAccountRepository accounts = mock(ChartOfAccountRepository.class);
        GeneralJournalService journals = mock(GeneralJournalService.class);
        AccountingReportService reports = mock(AccountingReportService.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        FiscalYear fiscalYear = new FiscalYear();
        fiscalYear.setId(7L);
        fiscalYear.setLabel("2025");
        fiscalYear.setStartDate(LocalDate.of(2025, 1, 1));
        fiscalYear.setEndDate(LocalDate.of(2025, 12, 31));
        fiscalYear.setStatus(FiscalYearStatus.OPEN);
        ChartOfAccount revenue = account(4000L, "4000", AccountType.REVENUE);
        ChartOfAccount expense = account(6000L, "6000", AccountType.EXPENSE);
        ChartOfAccount retainedEarnings = account(3100L, "3100", AccountType.EQUITY);

        when(companyContext.requireCompanyId()).thenReturn(1L);
        when(companyContext.requireCurrentRole()).thenReturn(UserRole.ACCOUNTANT);
        when(fiscalYears.findLockedByIdAndCompanyId(7L, 1L)).thenReturn(Optional.of(fiscalYear));
        when(fiscalYears.save(fiscalYear)).thenReturn(fiscalYear);
        when(reports.getFinancialReports(fiscalYear.getStartDate(), fiscalYear.getEndDate(),
                fiscalYear.getEndDate())).thenReturn(Map.of(
                        "trialBalanceBeforeClose", Map.of("balanced", true)));
        when(reports.getIncomeAccountBalances(fiscalYear.getStartDate(), fiscalYear.getEndDate()))
                .thenReturn(Map.of(
                        revenue.getId(), new BigDecimal("500.00"),
                        expense.getId(), new BigDecimal("200.00")));
        when(accounts.findByCompanyIdAndAccountTypeOrderByAccountNumberAsc(1L, AccountType.REVENUE))
                .thenReturn(List.of(revenue));
        when(accounts.findByCompanyIdAndAccountTypeOrderByAccountNumberAsc(1L, AccountType.EXPENSE))
                .thenReturn(List.of(expense));
        when(accounts.findByCompanyIdAndAccountNumber(1L, "3100"))
                .thenReturn(Optional.of(retainedEarnings));
        when(journals.createJournal(any(GeneralJournal.class))).thenAnswer(invocation -> {
            GeneralJournal journal = invocation.getArgument(0);
            journal.setId(99L);
            return journal;
        });
        when(journals.postJournal(99L, "tester")).thenAnswer(invocation -> {
            GeneralJournal journal = new GeneralJournal();
            journal.setId(99L);
            return journal;
        });
        FiscalYearCloseService service = service(
                fiscalYears, auditEvents, accounts, journals, reports, companyContext);

        service.close(7L);

        var journalCaptor = org.mockito.ArgumentCaptor.forClass(GeneralJournal.class);
        verify(journals).createJournal(journalCaptor.capture());
        GeneralJournal closingJournal = journalCaptor.getValue();
        assertEquals(LocalDate.of(2025, 12, 31), closingJournal.getJournalDate());
        assertEquals(new BigDecimal("500.00"), closingJournal.getEntries().get(0).getDebit());
        assertEquals(new BigDecimal("200.00"), closingJournal.getEntries().get(1).getCredit());
        assertEquals(new BigDecimal("300.00"), closingJournal.getEntries().get(2).getCredit());
        assertEquals(new BigDecimal("300.00"), fiscalYear.getNetIncome());
        assertEquals(FiscalYearStatus.CLOSED, fiscalYear.getStatus());
        assertEquals("tester", fiscalYear.getClosedBy());
        var auditCaptor = org.mockito.ArgumentCaptor.forClass(FiscalYearAuditEvent.class);
        verify(auditEvents).save(auditCaptor.capture());
        assertEquals(FiscalYearAuditEventType.CLOSED, auditCaptor.getValue().getEventType());
        assertEquals("tester", auditCaptor.getValue().getActor());
        assertEquals(new BigDecimal("300.00"), auditCaptor.getValue().getNetIncome());
        verify(reports).getFinancialReports(fiscalYear.getStartDate(), fiscalYear.getEndDate(),
                fiscalYear.getEndDate());
    }

    @Test
    void reopeningReversesTheClosingEntryAndClearsCloseMetadata() {
        FiscalYearRepository fiscalYears = mock(FiscalYearRepository.class);
        FiscalYearAuditEventRepository auditEvents = mock(FiscalYearAuditEventRepository.class);
        ChartOfAccountRepository accounts = mock(ChartOfAccountRepository.class);
        GeneralJournalService journals = mock(GeneralJournalService.class);
        AccountingReportService reports = mock(AccountingReportService.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        FiscalYear fiscalYear = new FiscalYear();
        fiscalYear.setId(7L);
        fiscalYear.setLabel("2025");
        fiscalYear.setEndDate(LocalDate.of(2025, 12, 31));
        fiscalYear.setStatus(FiscalYearStatus.CLOSED);
        fiscalYear.setClosedDate(LocalDate.of(2026, 1, 1));
        fiscalYear.setClosedBy("closer");
        fiscalYear.setNetIncome(new BigDecimal("300.00"));
        GeneralJournal closingJournal = new GeneralJournal();
        closingJournal.setId(99L);
        closingJournal.setJournalNumber("JL-99");
        fiscalYear.setClosingJournal(closingJournal);
        when(companyContext.requireCompanyId()).thenReturn(1L);
        when(companyContext.requireCurrentRole()).thenReturn(UserRole.ACCOUNTANT);
        when(fiscalYears.findLockedByIdAndCompanyId(7L, 1L)).thenReturn(Optional.of(fiscalYear));
        when(fiscalYears.save(fiscalYear)).thenReturn(fiscalYear);
        authenticateAs("reopener");
        GeneralJournal reversal = new GeneralJournal();
        reversal.setJournalNumber("REV-JL-99");
        when(journals.reverseJournal(99L, "Réouverture de l'exercice 2025",
                LocalDate.of(2025, 12, 31), "reopener")).thenReturn(reversal);
        FiscalYearCloseService service = service(
                fiscalYears, auditEvents, accounts, journals, reports, companyContext);

        FiscalYear reopened = service.reopen(7L);

        assertEquals(FiscalYearStatus.OPEN, reopened.getStatus());
        assertNull(reopened.getClosedDate());
        assertNull(reopened.getClosedBy());
        assertNull(reopened.getNetIncome());
        assertNull(reopened.getClosingJournal());
        verify(journals).reverseJournal(99L, "Réouverture de l'exercice 2025",
                LocalDate.of(2025, 12, 31), "reopener");
        var auditCaptor = org.mockito.ArgumentCaptor.forClass(FiscalYearAuditEvent.class);
        verify(auditEvents).save(auditCaptor.capture());
        assertEquals(FiscalYearAuditEventType.REOPENED, auditCaptor.getValue().getEventType());
        assertEquals("reopener", auditCaptor.getValue().getActor());
        assertEquals("REV-JL-99", auditCaptor.getValue().getJournalNumber());
    }

    @Test
    void closingActorMustComeFromAnAuthenticatedPrincipal() {
        FiscalYearRepository fiscalYears = mock(FiscalYearRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        FiscalYearCloseService service = service(
                fiscalYears, mock(FiscalYearAuditEventRepository.class),
                mock(ChartOfAccountRepository.class), mock(GeneralJournalService.class),
                mock(AccountingReportService.class), companyContext);

        assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> service.close(7L));
    }

    @Test
    void refusesClosingWhenRevenueAccountWithActivityIsInactive() {
        ClosingFixture fixture = closingFixture(false, true, AccountType.EQUITY, true);

        assertThrows(IllegalStateException.class, () -> fixture.service().close(7L));

        verify(fixture.journals(), org.mockito.Mockito.never()).createJournal(any(GeneralJournal.class));
    }

    @Test
    void refusesClosingWhenExpenseAccountWithActivityIsInactive() {
        ClosingFixture fixture = closingFixture(true, false, AccountType.EQUITY, true);

        assertThrows(IllegalStateException.class, () -> fixture.service().close(7L));

        verify(fixture.journals(), org.mockito.Mockito.never()).createJournal(any(GeneralJournal.class));
    }

    @Test
    void refusesClosingWhenRetainedEarningsAccountIsInactiveOrNotEquity() {
        ClosingFixture inactive = closingFixture(true, true, AccountType.EQUITY, false);
        assertThrows(IllegalStateException.class, () -> inactive.service().close(7L));
        verify(inactive.journals(), org.mockito.Mockito.never()).createJournal(any(GeneralJournal.class));

        ClosingFixture wrongType = closingFixture(true, true, AccountType.LIABILITY, true);
        assertThrows(IllegalStateException.class, () -> wrongType.service().close(7L));
        verify(wrongType.journals(), org.mockito.Mockito.never()).createJournal(any(GeneralJournal.class));
    }

    private ClosingFixture closingFixture(boolean revenueActive, boolean expenseActive,
                                          AccountType retainedEarningsType, boolean retainedEarningsActive) {
        authenticateAs("tester");
        FiscalYearRepository fiscalYears = mock(FiscalYearRepository.class);
        FiscalYearAuditEventRepository auditEvents = mock(FiscalYearAuditEventRepository.class);
        ChartOfAccountRepository accounts = mock(ChartOfAccountRepository.class);
        GeneralJournalService journals = mock(GeneralJournalService.class);
        AccountingReportService reports = mock(AccountingReportService.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        FiscalYear fiscalYear = new FiscalYear();
        fiscalYear.setId(7L);
        fiscalYear.setLabel("2025");
        fiscalYear.setStartDate(LocalDate.of(2025, 1, 1));
        fiscalYear.setEndDate(LocalDate.of(2025, 12, 31));
        fiscalYear.setStatus(FiscalYearStatus.OPEN);
        ChartOfAccount revenue = account(4000L, "4000", AccountType.REVENUE);
        revenue.setActive(revenueActive);
        ChartOfAccount expense = account(6000L, "6000", AccountType.EXPENSE);
        expense.setActive(expenseActive);
        ChartOfAccount retainedEarnings = account(3100L, "3100", retainedEarningsType);
        retainedEarnings.setActive(retainedEarningsActive);

        when(companyContext.requireCompanyId()).thenReturn(1L);
        when(companyContext.requireCurrentRole()).thenReturn(UserRole.ACCOUNTANT);
        when(fiscalYears.findLockedByIdAndCompanyId(7L, 1L)).thenReturn(Optional.of(fiscalYear));
        when(reports.getFinancialReports(fiscalYear.getStartDate(), fiscalYear.getEndDate(),
                fiscalYear.getEndDate())).thenReturn(Map.of(
                        "trialBalanceBeforeClose", Map.of("balanced", true)));
        when(reports.getIncomeAccountBalances(fiscalYear.getStartDate(), fiscalYear.getEndDate()))
                .thenReturn(Map.of(revenue.getId(), new BigDecimal("500.00"),
                        expense.getId(), new BigDecimal("200.00")));
        when(accounts.findByCompanyIdAndAccountTypeOrderByAccountNumberAsc(1L, AccountType.REVENUE))
                .thenReturn(List.of(revenue));
        when(accounts.findByCompanyIdAndAccountTypeOrderByAccountNumberAsc(1L, AccountType.EXPENSE))
                .thenReturn(List.of(expense));
        when(accounts.findByCompanyIdAndAccountNumber(1L, "3100"))
                .thenReturn(Optional.of(retainedEarnings));
        return new ClosingFixture(service(fiscalYears, auditEvents, accounts, journals,
                reports, companyContext), journals);
    }

    private record ClosingFixture(FiscalYearCloseService service, GeneralJournalService journals) {
    }

    private FiscalYearCloseService service(FiscalYearRepository fiscalYears,
                                           FiscalYearAuditEventRepository auditEvents,
                                           ChartOfAccountRepository accounts,
                                           GeneralJournalService journals,
                                           AccountingReportService reports,
                                           CurrentCompanyContext companyContext) {
        FiscalYearCloseService service = new FiscalYearCloseService();
        org.springframework.test.util.ReflectionTestUtils.setField(service, "fiscalYearRepository", fiscalYears);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "auditEventRepository", auditEvents);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "accountRepository", accounts);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "journalService", journals);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "reportService", reports);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "companyContext", companyContext);
        return service;
    }

    private ChartOfAccount account(Long id, String number, AccountType type) {
        ChartOfAccount account = new ChartOfAccount();
        account.setId(id);
        account.setAccountNumber(number);
        account.setAccountName(number);
        account.setAccountType(type);
        account.setActive(true);
        return account;
    }

    private void authenticateAs(String username) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(username, null, List.of()));
    }
}
