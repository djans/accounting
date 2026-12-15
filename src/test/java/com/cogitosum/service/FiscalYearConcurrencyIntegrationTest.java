package com.cogitosum.service;

import com.cogitosum.entity.AccountType;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.FiscalYear;
import com.cogitosum.entity.FiscalYearAuditEventType;
import com.cogitosum.entity.FiscalYearStatus;
import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.JournalEntry;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.repository.FiscalYearAuditEventRepository;
import com.cogitosum.repository.FiscalYearRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.support.WithMockUser;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql=")
@WithMockUser(username = "test-admin@example.test", roles = "ADMIN")
class FiscalYearConcurrencyIntegrationTest {

    @Autowired private CurrentCompanyContext companyContext;
    @Autowired private FiscalYearService fiscalYearService;
    @Autowired private FiscalYearCloseService fiscalYearCloseService;
    @Autowired private ChartOfAccountService accountService;
    @Autowired private GeneralJournalService journalService;
    @Autowired private GeneralJournalRepository journalRepository;
    @Autowired private FiscalYearRepository fiscalYearRepository;
    @Autowired private FiscalYearAuditEventRepository auditEventRepository;

    @Test
    void simultaneousOverlappingFiscalYearCreationPersistsOnlyOneYear() throws Exception {
        String unique = uniqueToken();
        LocalDate start = startDate(unique);
        LocalDate end = start.withMonth(12).withDayOfMonth(31);

        List<Object> results = runTogether(
                () -> fiscalYearService.createFiscalYear("Concurrent A " + unique, start, end),
                () -> fiscalYearService.createFiscalYear("Concurrent B " + unique, start, end));

        assertEquals(1, results.stream().filter(FiscalYear.class::isInstance).count());
        assertEquals(1, results.stream().filter(IllegalArgumentException.class::isInstance).count());
        List<FiscalYear> overlapping = fiscalYearService.getAll().stream()
                .filter(year -> !year.getEndDate().isBefore(start) && !year.getStartDate().isAfter(end))
                .toList();
        assertEquals(1, overlapping.size());
    }

    @Test
    void closeAndPostingSerializeOnTheSameFiscalYear() throws Exception {
        Fixture fixture = fixture(uniqueToken());
        GeneralJournal candidate = journal(fixture.start().plusMonths(3), fixture.cash(),
                fixture.revenue(), "FY-CONCURRENT-POST-" + uniqueToken());
        GeneralJournal draft = journalService.createManualJournal(candidate);

        List<Object> results = runTogether(
                () -> fiscalYearCloseService.close(fixture.fiscalYear().getId()),
                () -> journalService.postJournal(draft.getId(), "concurrent-poster"));

        FiscalYear closed = fiscalYearRepository.findByIdAndCompanyId(
                fixture.fiscalYear().getId(), companyContext.requireCompanyId()).orElseThrow();
        assertEquals(FiscalYearStatus.CLOSED, closed.getStatus());
        assertEquals(1, results.stream().filter(FiscalYear.class::isInstance).count());
        Object postingResult = results.stream()
                .filter(result -> !(result instanceof FiscalYear))
                .findFirst()
                .orElseThrow();
        boolean candidatePosted = postingResult instanceof GeneralJournal;
        if (candidatePosted) {
            assertEquals(JournalStatus.POSTED, ((GeneralJournal) postingResult).getStatus());
        } else {
            assertInstanceOf(RuntimeException.class, postingResult);
            assertEquals(JournalStatus.DRAFT, journalRepository.findByIdAndCompanyId(
                    draft.getId(), companyContext.requireCompanyId()).orElseThrow().getStatus());
        }

        GeneralJournal closeJournal = journalRepository.findByCompanyIdAndReference(
                companyContext.requireCompanyId(), "FY-CLOSE-" + closed.getId()).orElseThrow();
        assertEquals(JournalStatus.POSTED, closeJournal.getStatus());
        BigDecimal revenueDebit = closeJournal.getEntries().stream()
                .filter(entry -> entry.getAccount().getId().equals(fixture.revenue().getId()))
                .map(JournalEntry::getDebit)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(new BigDecimal(candidatePosted ? "200.00" : "100.00"), revenueDebit);
        assertEquals(1, auditEventRepository
                .findByFiscalYearIdAndCompanyIdOrderByOccurredAtDescIdDesc(
                        closed.getId(), companyContext.requireCompanyId())
                .stream().filter(event -> event.getEventType() == FiscalYearAuditEventType.CLOSED).count());
    }

    @Test
    void simultaneousCloseRequestsCreateOneCloseJournalAndOneAuditEvent() throws Exception {
        Fixture fixture = fixture(uniqueToken());

        List<Object> results = runTogether(
                () -> fiscalYearCloseService.close(fixture.fiscalYear().getId()),
                () -> fiscalYearCloseService.close(fixture.fiscalYear().getId()));

        assertEquals(1, results.stream().filter(FiscalYear.class::isInstance).count());
        assertEquals(1, results.stream().filter(IllegalStateException.class::isInstance).count());
        FiscalYear closed = fiscalYearRepository.findByIdAndCompanyId(
                fixture.fiscalYear().getId(), companyContext.requireCompanyId()).orElseThrow();
        assertEquals(FiscalYearStatus.CLOSED, closed.getStatus());
        assertNotNull(closed.getClosingJournal());
        assertEquals(JournalStatus.POSTED, closed.getClosingJournal().getStatus());
        assertEquals(1, journalRepository.findAllByCompanyId(companyContext.requireCompanyId()).stream()
                .filter(journal -> ("FY-CLOSE-" + closed.getId()).equals(journal.getReference()))
                .count());
        assertEquals(1, auditEventRepository
                .findByFiscalYearIdAndCompanyIdOrderByOccurredAtDescIdDesc(
                        closed.getId(), companyContext.requireCompanyId())
                .stream().filter(event -> event.getEventType() == FiscalYearAuditEventType.CLOSED).count());
    }

    private Fixture fixture(String unique) {
        LocalDate start = startDate(unique);
        LocalDate end = start.withMonth(12).withDayOfMonth(31);
        ChartOfAccount cash = account("FY-CASH-" + unique, "Fiscal year cash " + unique, AccountType.ASSET);
        ChartOfAccount revenue = account("FY-REV-" + unique, "Fiscal year revenue " + unique, AccountType.REVENUE);
        ChartOfAccount retainedEarnings = accountService.getAccountByNumber(FiscalYearCloseService.RETAINED_EARNINGS)
                .orElseGet(() -> account(FiscalYearCloseService.RETAINED_EARNINGS,
                        "Retained earnings", AccountType.EQUITY));
        assertEquals(AccountType.EQUITY, retainedEarnings.getAccountType());

        FiscalYear fiscalYear = new FiscalYear();
        fiscalYear.setLabel("Concurrent close " + unique);
        fiscalYear.setStartDate(start);
        fiscalYear.setEndDate(end);
        fiscalYear = fiscalYearService.createFiscalYear(fiscalYear);

        GeneralJournal activity = journal(start.plusMonths(2), cash, revenue, "FY-ACTIVITY-" + unique);
        GeneralJournal savedActivity = journalService.createManualJournal(activity);
        journalService.postJournal(savedActivity.getId(), "fiscal-year-test");
        return new Fixture(fiscalYear, start, cash, revenue);
    }

    private ChartOfAccount account(String number, String name, AccountType type) {
        ChartOfAccount account = new ChartOfAccount();
        account.setAccountNumber(number);
        account.setAccountName(name);
        account.setAccountType(type);
        account.setDescription("Fiscal-year concurrency integration fixture");
        return accountService.createAccount(account);
    }

    private GeneralJournal journal(LocalDate date, ChartOfAccount debitAccount,
                                   ChartOfAccount creditAccount, String reference) {
        GeneralJournal journal = new GeneralJournal();
        journal.setReference(reference);
        journal.setJournalDate(date);
        journal.setNarrative("Fiscal-year concurrency integration fixture");
        journal.getEntries().add(entry(debitAccount, "100.00", "0.00", 1));
        journal.getEntries().add(entry(creditAccount, "0.00", "100.00", 2));
        return journal;
    }

    private JournalEntry entry(ChartOfAccount account, String debit, String credit, int lineNumber) {
        JournalEntry entry = new JournalEntry();
        entry.setAccount(account);
        entry.setDebit(new BigDecimal(debit));
        entry.setCredit(new BigDecimal(credit));
        entry.setLineNumber(lineNumber);
        return entry;
    }

    private List<Object> runTogether(Callable<?> first, Callable<?> second) throws Exception {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Object> firstResult = executor.submit(
                    () -> runWithAuthentication(first, authentication, ready, start));
            Future<Object> secondResult = executor.submit(
                    () -> runWithAuthentication(second, authentication, ready, start));
            assertTrue(ready.await(30, TimeUnit.SECONDS), "Both fiscal-year workers should reach the start barrier");
            start.countDown();
            return List.of(result(firstResult), result(secondResult));
        } finally {
            executor.shutdownNow();
        }
    }

    private Object runWithAuthentication(Callable<?> operation, Authentication authentication,
                                         CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        start.await();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        try {
            return operation.call();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private Object result(Future<Object> result) throws Exception {
        try {
            return result.get(60, TimeUnit.SECONDS);
        } catch (ExecutionException exception) {
            return exception.getCause();
        }
    }

    private LocalDate startDate(String unique) {
        int year = 3000 + Math.floorMod(unique.hashCode(), 6000);
        return LocalDate.of(year, 1, 1);
    }

    private String uniqueToken() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private record Fixture(FiscalYear fiscalYear, LocalDate start, ChartOfAccount cash,
                           ChartOfAccount revenue) {
    }
}
