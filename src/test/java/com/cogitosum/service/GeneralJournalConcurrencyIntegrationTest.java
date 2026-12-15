package com.cogitosum.service;

import com.cogitosum.entity.AccountType;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.FiscalYear;
import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.JournalEntry;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.repository.GeneralJournalRepository;
import com.cogitosum.repository.GeneralLedgerRepository;
import com.cogitosum.repository.JournalEntryRepository;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql=")
@WithMockUser(username = "test-admin@example.test", roles = "ADMIN")
class GeneralJournalConcurrencyIntegrationTest {

    @Autowired private CurrentCompanyContext companyContext;
    @Autowired private FiscalYearService fiscalYearService;
    @Autowired private ChartOfAccountService accountService;
    @Autowired private GeneralJournalService journalService;
    @Autowired private GeneralJournalRepository journalRepository;
    @Autowired private GeneralLedgerRepository ledgerRepository;
    @Autowired private JournalEntryRepository journalEntryRepository;

    @Test
    void datedReportQueriesExcludeOpeningDateActivityFromAccountsWithOpeningBalances() {
        String unique = UUID.randomUUID().toString().replace("-", "");
        int year = 2100 + Math.floorMod(unique.hashCode(), 800);
        LocalDate fiscalStart = LocalDate.of(year, 1, 1);
        LocalDate fiscalEnd = LocalDate.of(year, 12, 31);
        LocalDate openingDate = LocalDate.of(year, 2, 1);
        fiscalYearService.createFiscalYear(fiscalYear("Opening balance report " + unique, fiscalStart, fiscalEnd));

        ChartOfAccount openingAccount = new ChartOfAccount();
        openingAccount.setAccountNumber("OB-" + unique.substring(0, 8));
        openingAccount.setAccountName("Opening balance report account");
        openingAccount.setAccountType(AccountType.ASSET);
        openingAccount.setDescription("Opening balance date query fixture");
        openingAccount.setOpeningBalance(new BigDecimal("500.00"));
        openingAccount.setOpeningBalanceDate(openingDate);
        ChartOfAccount savedOpeningAccount = accountService.createAccount(openingAccount);
        ChartOfAccount counterAccount = account("OC-" + unique.substring(0, 8),
                "Opening balance counter account", AccountType.EQUITY);

        for (int day = 0; day <= 2; day++) {
            LocalDate journalDate = openingDate.minusDays(1).plusDays(day);
            GeneralJournal draft = journalService.createManualJournal(
                    journal(journalDate, savedOpeningAccount, counterAccount, unique + "-" + day));
            journalService.postJournal(draft.getId(), "opening-balance-query-test");
        }

        Long companyId = companyContext.requireCompanyId();
        List<JournalEntry> throughOpeningDate = journalEntryRepository.findReportEntriesThroughDate(
                companyId, List.of(JournalStatus.POSTED), openingDate.plusDays(1));
        List<LocalDate> accountDates = throughOpeningDate.stream()
                .filter(entry -> entry.getAccount().getId().equals(savedOpeningAccount.getId()))
                .map(entry -> entry.getJournal().getJournalDate())
                .toList();
        assertEquals(List.of(openingDate.plusDays(1)), accountDates);

        List<Object[]> balances = journalEntryRepository.sumLedgerDebitCreditByAccountThroughDate(
                companyId, List.of(JournalStatus.POSTED), openingDate.plusDays(1));
        Object[] accountBalance = balances.stream()
                .filter(row -> savedOpeningAccount.getId().equals(row[0]))
                .findFirst()
                .orElseThrow();
        assertEquals(new BigDecimal("100.00"), accountBalance[1]);
        assertEquals(new BigDecimal("0.00"), accountBalance[2]);
    }

    @Test
    void simultaneousPostingAndReversalEachApplyOnlyOnce() throws Exception {
        String unique = UUID.randomUUID().toString().replace("-", "");
        int year = 2100 + Math.floorMod(unique.hashCode(), 800);
        LocalDate start = LocalDate.of(year, 1, 1);
        LocalDate end = LocalDate.of(year, 12, 31);
        fiscalYearService.createFiscalYear(fiscalYear("Concurrent journal " + unique, start, end));
        ChartOfAccount debitAccount = account("CJ-D-" + unique.substring(0, 8),
                "Concurrent debit " + unique.substring(0, 8), AccountType.ASSET);
        ChartOfAccount creditAccount = account("CJ-C-" + unique.substring(0, 8),
                "Concurrent credit " + unique.substring(0, 8), AccountType.REVENUE);
        GeneralJournal draft = journalService.createManualJournal(
                journal(start.plusMonths(2), debitAccount, creditAccount, unique));

        assertOnlyOneSucceeds(
                () -> journalService.postJournal(draft.getId(), "concurrent-poster-1"),
                () -> journalService.postJournal(draft.getId(), "concurrent-poster-2"));
        GeneralJournal posted = journalRepository.findByIdAndCompanyId(
                draft.getId(), companyContext.requireCompanyId()).orElseThrow();
        assertEquals(JournalStatus.POSTED, posted.getStatus());

        assertOnlyOneSucceeds(
                () -> journalService.reverseJournal(
                        posted.getId(), "Concurrent correction", end, "concurrent-reverser-1"),
                () -> journalService.reverseJournal(
                        posted.getId(), "Concurrent correction", end, "concurrent-reverser-2"));
        GeneralJournal reversed = journalRepository.findByIdAndCompanyId(
                posted.getId(), companyContext.requireCompanyId()).orElseThrow();
        assertEquals(JournalStatus.REVERSED, reversed.getStatus());
        GeneralJournal reversal = journalRepository.findByCompanyIdAndReference(
                companyContext.requireCompanyId(), "Reversal of " + posted.getJournalNumber()).orElseThrow();
        assertEquals(JournalStatus.POSTED, reversal.getStatus());

        var debitLedger = ledgerRepository.findByCompanyIdAndAccountId(
                companyContext.requireCompanyId(), debitAccount.getId()).orElseThrow();
        var creditLedger = ledgerRepository.findByCompanyIdAndAccountId(
                companyContext.requireCompanyId(), creditAccount.getId()).orElseThrow();
        assertEquals(new BigDecimal("100.00"), debitLedger.getDebitBalance());
        assertEquals(new BigDecimal("100.00"), debitLedger.getCreditBalance());
        assertEquals(new BigDecimal("100.00"), creditLedger.getDebitBalance());
        assertEquals(new BigDecimal("100.00"), creditLedger.getCreditBalance());
    }

    private void assertOnlyOneSucceeds(Callable<GeneralJournal> first, Callable<GeneralJournal> second)
            throws Exception {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<GeneralJournal> firstResult = executor.submit(
                    () -> runTogether(first, authentication, ready, start));
            Future<GeneralJournal> secondResult = executor.submit(
                    () -> runTogether(second, authentication, ready, start));
            assertTrue(ready.await(30, TimeUnit.SECONDS), "Both posting workers should reach the start barrier");
            start.countDown();

            int successes = 0;
            int rejections = 0;
            for (Future<GeneralJournal> result : List.of(firstResult, secondResult)) {
                try {
                    assertEquals(JournalStatus.POSTED, result.get(30, TimeUnit.SECONDS).getStatus());
                    successes++;
                } catch (ExecutionException exception) {
                    assertTrue(exception.getCause() instanceof IllegalArgumentException);
                    rejections++;
                }
            }
            assertEquals(1, successes);
            assertEquals(1, rejections);
        } finally {
            executor.shutdownNow();
        }
    }

    private GeneralJournal runTogether(Callable<GeneralJournal> operation, Authentication authentication,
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

    private FiscalYear fiscalYear(String label, LocalDate start, LocalDate end) {
        FiscalYear fiscalYear = new FiscalYear();
        fiscalYear.setLabel(label);
        fiscalYear.setStartDate(start);
        fiscalYear.setEndDate(end);
        return fiscalYear;
    }

    private ChartOfAccount account(String number, String name, AccountType type) {
        ChartOfAccount account = new ChartOfAccount();
        account.setAccountNumber(number);
        account.setAccountName(name);
        account.setAccountType(type);
        account.setDescription("Concurrent journal integration fixture");
        return accountService.createAccount(account);
    }

    private GeneralJournal journal(LocalDate date, ChartOfAccount debitAccount,
                                   ChartOfAccount creditAccount, String unique) {
        GeneralJournal journal = new GeneralJournal();
        journal.setReference("MANUAL-CONCURRENT-" + unique);
        journal.setJournalDate(date);
        journal.setNarrative("Concurrent journal integration fixture");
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
}
