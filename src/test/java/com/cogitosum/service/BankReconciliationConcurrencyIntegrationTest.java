package com.cogitosum.service;

import com.cogitosum.entity.AccountCategory;
import com.cogitosum.entity.AccountType;
import com.cogitosum.entity.BankReconciliationSession;
import com.cogitosum.entity.BankTransaction;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.Company;
import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.JournalEntry;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.repository.BankReconciliationLineRepository;
import com.cogitosum.repository.BankReconciliationSessionRepository;
import com.cogitosum.repository.BankTransactionRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import com.cogitosum.repository.JournalEntryRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql=")
@WithMockUser(username = "test-admin@example.test", roles = "ADMIN")
class BankReconciliationConcurrencyIntegrationTest {

    @Autowired private CurrentCompanyContext companyContext;
    @Autowired private ChartOfAccountService accountService;
    @Autowired private BankReconciliationService reconciliationService;
    @Autowired private BankTransactionRepository bankTransactionRepository;
    @Autowired private GeneralJournalRepository journalRepository;
    @Autowired private JournalEntryRepository journalEntryRepository;
    @Autowired private BankReconciliationSessionRepository sessionRepository;

    @MockitoBean
    private BankReconciliationLineRepository reconciliationLineRepository;

    @Test
    void failureSavingReconciliationLinesRollsBackSessionAndClearedEntries() {
        String unique = uniqueToken();
        ChartOfAccount bank = account("BR-F-" + unique, "Bank rollback " + unique, AccountCategory.BANK);
        JournalEntry entry = postedBankEntry(bank, "10.00", unique + "-ROLLBACK");
        when(reconciliationLineRepository.saveAll(any()))
                .thenThrow(new IllegalStateException("Simulated report-line persistence failure"));

        assertThrows(IllegalStateException.class, () -> reconciliationService.reconcile(
                bank.getId(), LocalDate.of(2097, 6, 30), new BigDecimal("10.00"), List.of(entry.getId())));

        assertTrue(sessionRepository
                .findByCompanyIdAndBankAccountIdOrderByStatementDateDescIdDesc(
                        companyContext.requireCompanyId(), bank.getId())
                .isEmpty());
        assertFalse(journalEntryRepository.findById(entry.getId()).orElseThrow().isCleared());
    }

    @Test
    void simultaneousMatchesCannotClaimTheSameJournalEntry() throws Exception {
        String unique = uniqueToken();
        ChartOfAccount bank = account("BR-M-" + unique, "Bank match " + unique, AccountCategory.BANK);
        JournalEntry entry = postedBankEntry(bank, "25.00", unique + "-MATCH");
        BankTransaction first = importedTransaction(bank, "25.00", unique + "-1");
        BankTransaction second = importedTransaction(bank, "25.00", unique + "-2");
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        assertOnlyOneSucceeds(
                () -> {
                    reconciliationService.matchImportedTransaction(first.getId(), entry.getId());
                    return null;
                },
                () -> {
                    reconciliationService.matchImportedTransaction(second.getId(), entry.getId());
                    return null;
                },
                authentication);

        List<BankTransaction> transactions = bankTransactionRepository
                .findByCompanyIdAndBankAccountIdOrderByTransactionDateDescIdDesc(
                        companyContext.requireCompanyId(), bank.getId());
        assertEquals(1, transactions.stream().filter(row -> row.getMatchedJournalEntry() != null).count());
    }

    @Test
    void simultaneousImportsOfTheSameFilePersistOnlyOneCompleteBatch() throws Exception {
        String unique = uniqueToken();
        ChartOfAccount bank = account("BR-I-" + unique, "Bank import " + unique, AccountCategory.BANK);
        byte[] statement = ("Date,Description,Amount,Reference\n"
                + "2097-06-15,Concurrent duplicate,10.00," + unique + "-1\n"
                + "2097-06-16,Concurrent second,5.00," + unique + "-2\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        assertOnlyOneSucceeds(
                () -> reconciliationService.importCsv(bank.getId(), statement),
                () -> reconciliationService.importCsv(bank.getId(), statement),
                authentication);

        List<BankTransaction> transactions = bankTransactionRepository
                .findByCompanyIdAndBankAccountIdOrderByTransactionDateDescIdDesc(
                        companyContext.requireCompanyId(), bank.getId());
        assertEquals(2, transactions.size());
    }

    @Test
    void simultaneousReconciliationsForOneAccountCommitOnlyOneSession() throws Exception {
        String unique = uniqueToken();
        ChartOfAccount bank = account("BR-R-" + unique, "Bank reconcile " + unique, AccountCategory.BANK);
        JournalEntry first = postedBankEntry(bank, "10.00", unique + "-RECON-1");
        JournalEntry second = postedBankEntry(bank, "10.00", unique + "-RECON-2");
        LocalDate statementDate = LocalDate.of(2097, 6, 30);
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        assertOnlyOneSucceeds(
                () -> reconciliationService.reconcile(
                        bank.getId(), statementDate, new BigDecimal("10.00"), List.of(first.getId())),
                () -> reconciliationService.reconcile(
                        bank.getId(), statementDate, new BigDecimal("10.00"), List.of(second.getId())),
                authentication);

        List<BankReconciliationSession> sessions = sessionRepository
                .findByCompanyIdAndBankAccountIdOrderByStatementDateDescIdDesc(
                        companyContext.requireCompanyId(), bank.getId());
        assertEquals(1, sessions.size());
        long clearedEntries = journalEntryRepository
                .findByJournalCompanyIdAndAccountIdAndClearedAndJournalStatus(
                        companyContext.requireCompanyId(), bank.getId(), true, JournalStatus.POSTED)
                .size();
        assertEquals(1, clearedEntries);
    }

    private void assertOnlyOneSucceeds(Callable<?> first, Callable<?> second, Authentication authentication)
            throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> firstResult = executor.submit(() -> runTogether(first, authentication, ready, start));
            Future<?> secondResult = executor.submit(() -> runTogether(second, authentication, ready, start));
            assertTrue(ready.await(30, TimeUnit.SECONDS), "Both workers should reach the start barrier");
            start.countDown();

            int successes = 0;
            int rejections = 0;
            for (Future<?> result : List.of(firstResult, secondResult)) {
                try {
                    result.get(30, TimeUnit.SECONDS);
                    successes++;
                } catch (ExecutionException exception) {
                    assertTrue(exception.getCause() instanceof IllegalArgumentException,
                            "Concurrent operation should be rejected by the reconciliation rules");
                    rejections++;
                }
            }
            assertEquals(1, successes);
            assertEquals(1, rejections);
        } finally {
            executor.shutdownNow();
        }
    }

    private Object runTogether(Callable<?> operation, Authentication authentication,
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

    private ChartOfAccount account(String number, String name, AccountCategory category) {
        ChartOfAccount account = new ChartOfAccount();
        account.setAccountNumber(number);
        account.setAccountName(name);
        account.setAccountType(AccountType.ASSET);
        account.setCategory(category);
        account.setDescription("Bank reconciliation concurrency fixture");
        account.setCurrency("CAD");
        account.setOpeningBalance(BigDecimal.ZERO);
        return accountService.createAccount(account);
    }

    private JournalEntry postedBankEntry(ChartOfAccount bank, String amount, String unique) {
        GeneralJournal journal = new GeneralJournal();
        journal.setCompany(companyContext.requireCompany());
        journal.setJournalNumber("BR-" + unique);
        journal.setJournalDate(LocalDate.of(2097, 6, 15));
        journal.setNarrative("Bank reconciliation concurrency fixture");
        journal.setStatus(JournalStatus.POSTED);
        JournalEntry entry = new JournalEntry();
        entry.setJournal(journal);
        entry.setAccount(bank);
        entry.setDebit(new BigDecimal(amount));
        entry.setCredit(BigDecimal.ZERO);
        entry.setLineNumber(1);
        journal.getEntries().add(entry);
        journalRepository.saveAndFlush(journal);
        return entry;
    }

    private BankTransaction importedTransaction(ChartOfAccount bank, String amount, String suffix) {
        BankTransaction transaction = new BankTransaction();
        transaction.setCompany(companyContext.requireCompany());
        transaction.setBankAccount(bank);
        transaction.setTransactionDate(LocalDate.of(2097, 6, 15));
        transaction.setDescription("Concurrency test transaction");
        transaction.setAmount(new BigDecimal(amount));
        transaction.setSourceHash(hash("source-" + suffix));
        transaction.setSourceRowHash(hash("row-" + suffix));
        transaction.setReconciled(false);
        return bankTransactionRepository.saveAndFlush(transaction);
    }

    private String uniqueToken() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    private String hash(String value) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
