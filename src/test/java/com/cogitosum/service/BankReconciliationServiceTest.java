package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.BankReconciliationLineRepository;
import com.cogitosum.repository.BankReconciliationSessionRepository;
import com.cogitosum.repository.BankTransactionRepository;
import com.cogitosum.repository.BankCategorizationRuleRepository;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.GeneralLedgerRepository;
import com.cogitosum.repository.JournalEntryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BankReconciliationServiceTest {

    @Mock private BankTransactionRepository bankTransactions;
    @Mock private BankCategorizationRuleRepository categorizationRules;
    @Mock private BankReconciliationSessionRepository sessions;
    @Mock private BankReconciliationLineRepository reconciliationLines;
    @Mock private ChartOfAccountRepository accounts;
    @Mock private GeneralLedgerRepository ledgers;
    @Mock private JournalEntryRepository journalEntries;
    @Mock private ChequeService chequeService;
    @Mock private PaymentService paymentService;
    @Mock private BillPaymentService billPaymentService;
    @Mock private CurrentCompanyContext companyContext;

    private BankReconciliationService service;
    private Company company;
    private ChartOfAccount account;

    @BeforeEach
    void setUp() {
        service = new BankReconciliationService(
                bankTransactions, categorizationRules, sessions, reconciliationLines, accounts, ledgers, journalEntries,
                chequeService, paymentService, billPaymentService, companyContext);
        company = new Company();
        company.setId(1L);
        account = new ChartOfAccount();
        account.setId(10L);
        account.setCategory(AccountCategory.BANK);
        account.setAccountType(AccountType.ASSET);
        account.setActive(true);
        account.setCurrency("CAD");
        account.setOpeningBalance(new BigDecimal("100.00"));
        lenient().when(companyContext.requireCompanyId()).thenReturn(1L);
        lenient().when(companyContext.requireCompany()).thenReturn(company);
    }

    @Test
    void importCsvAcceptsUtf8BomQuotedFieldsAndParenthesizedNegativeAmounts() {
        when(accounts.findByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(account));
        when(bankTransactions.existsByCompanyIdAndBankAccountIdAndSourceHash(eq(1L), eq(10L), anyString()))
                .thenReturn(false);
        when(bankTransactions.findByCompanyIdAndBankAccountIdAndSourceRowHashIn(eq(1L), eq(10L), anyCollection()))
                .thenReturn(List.of());

        String csv = "\uFEFFDate,Description,Amount,Reference\r\n"
                + "2026-01-02,\"Coffee, meeting\",(12.50),\"REF, 1\"\r\n"
                + "2026-01-03,\"Deposit \"\"A\"\"\",100.00,\r\n";
        BankReconciliationService.ImportResult result = service.importCsv(
                10L, csv.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        assertEquals(2, result.importedCount());
        @SuppressWarnings({"rawtypes", "unchecked"})
        ArgumentCaptor<Iterable<BankTransaction>> captured =
                (ArgumentCaptor) ArgumentCaptor.forClass(Iterable.class);
        verify(bankTransactions).saveAllAndFlush(captured.capture());
        List<BankTransaction> imported = new java.util.ArrayList<>();
        captured.getValue().forEach(imported::add);
        assertEquals(new BigDecimal("-12.50"), imported.get(0).getAmount());
        assertEquals("Coffee, meeting", imported.get(0).getDescription());
        assertEquals("REF, 1", imported.get(0).getReference());
        assertEquals("Deposit \"A\"", imported.get(1).getDescription());
        assertFalse(imported.get(0).isReconciled());
        assertEquals(result.sourceHash(), imported.get(0).getSourceHash());
    }

    @Test
    void importCsvRejectsInvalidRowsBeforeWritingAnything() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () ->
                service.importCsv(10L, "Date,Description,Amount\n2026-01-01,Invalid,12.345\n"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)));

        assertTrue(exception.getMessage().contains("invalid Amount"));
        verifyNoInteractions(bankTransactions);
    }

    @Test
    void importCsvRejectsRowsAlreadyImportedForThisCompanyAndAccount() {
        when(accounts.findByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(account));
        when(bankTransactions.existsByCompanyIdAndBankAccountIdAndSourceHash(eq(1L), eq(10L), anyString()))
                .thenReturn(false);
        when(bankTransactions.findByCompanyIdAndBankAccountIdAndSourceRowHashIn(eq(1L), eq(10L), anyCollection()))
                .thenReturn(List.of(new BankTransaction()));

        assertThrows(IllegalArgumentException.class, () ->
                service.importCsv(10L, "Date,Description,Amount\n2026-01-01,Duplicate,12.00\n"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)));

        verify(bankTransactions, never()).saveAllAndFlush(any());
    }

    @Test
    void importOfxUsesFitidAsStableDuplicateKeyAcrossChangedFiles() {
        when(accounts.findByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(account));
        when(bankTransactions.existsByCompanyIdAndBankAccountIdAndSourceHash(eq(1L), eq(10L), anyString()))
                .thenReturn(false);
        when(bankTransactions.findByCompanyIdAndBankAccountIdAndSourceRowHashIn(
                eq(1L), eq(10L), anyCollection())).thenReturn(List.of(new BankTransaction()));
        String ofx = "OFXHEADER:100\nDATA:OFXSGML\n<OFX><BANKTRANLIST><STMTTRN>"
                + "<DTPOSTED>20261001<TRNAMT>-12.50<FITID>stable-1<NAME>Shop</STMTTRN>"
                + "</BANKTRANLIST></OFX>";

        assertThrows(IllegalArgumentException.class, () -> service.importOfx(10L,
                ofx.getBytes(java.nio.charset.StandardCharsets.UTF_8)));

        verify(bankTransactions, never()).saveAllAndFlush(any());
    }

    @Test
    void importOfxRejectsNonCadCurrencyAndMismatchedConfiguredAccountWithoutSavingRows() {
        when(accounts.findByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(account));
        account.setBankStatementAccountIdHash(BankStatementAccountIdentity.hash("ACCT-123"));

        assertThrows(IllegalArgumentException.class, () -> service.importOfx(10L,
                ofx("USD", "ACCT-123").getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class, () -> service.importOfx(10L,
                ofx("CAD", "ACCT-456").getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class, () -> service.importOfx(10L,
                ofx("CAD", null).getBytes(java.nio.charset.StandardCharsets.UTF_8)));

        verify(bankTransactions, never()).saveAllAndFlush(any());
    }

    @Test
    void importOfxAllowsMissingMetadataOnlyWhenTheSourceAccountIsNotConfigured() {
        when(accounts.findByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(account));
        when(bankTransactions.existsByCompanyIdAndBankAccountIdAndSourceHash(eq(1L), eq(10L), anyString()))
                .thenReturn(false);
        when(bankTransactions.findByCompanyIdAndBankAccountIdAndSourceRowHashIn(
                eq(1L), eq(10L), anyCollection())).thenReturn(List.of());
        when(categorizationRules.findByCompanyIdAndActiveTrueOrderByPriorityAscIdAsc(1L)).thenReturn(List.of());
        String statement = ofx(null, null);

        BankReconciliationService.ImportResult result = service.importOfx(
                10L, statement.getBytes(java.nio.charset.StandardCharsets.UTF_8));

        assertEquals(1, result.importedCount());
        verify(bankTransactions).saveAllAndFlush(any());
    }

    @Test
    void importSelectsLowestPriorityMatchingCompanyRuleAsSuggestion() {
        when(accounts.findByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(account));
        when(bankTransactions.existsByCompanyIdAndBankAccountIdAndSourceHash(eq(1L), eq(10L), anyString()))
                .thenReturn(false);
        when(bankTransactions.findByCompanyIdAndBankAccountIdAndSourceRowHashIn(eq(1L), eq(10L), anyCollection()))
                .thenReturn(List.of());
        ChartOfAccount broadTarget = new ChartOfAccount();
        broadTarget.setId(20L);
        ChartOfAccount specificTarget = new ChartOfAccount();
        specificTarget.setId(21L);
        BankCategorizationRule broad = rule(1L, "coffee", 5, broadTarget);
        BankCategorizationRule specific = rule(2L, "coffee shop", 20, specificTarget);
        when(categorizationRules.findByCompanyIdAndActiveTrueOrderByPriorityAscIdAsc(1L))
                .thenReturn(List.of(broad, specific));

        service.importCsv(10L, "Date,Description,Amount\n2026-10-01,Coffee Shop,-12.00\n"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));

        @SuppressWarnings({"rawtypes", "unchecked"})
        ArgumentCaptor<Iterable<BankTransaction>> captured =
                (ArgumentCaptor) ArgumentCaptor.forClass(Iterable.class);
        verify(bankTransactions).saveAllAndFlush(captured.capture());
        BankTransaction imported = captured.getValue().iterator().next();
        assertEquals(broadTarget, imported.getSuggestedCategory());
        assertEquals(broad, imported.getCategorizationRule());
        assertFalse(imported.isCategoryReviewed());
    }

    @Test
    void reviewingTransactionFromAnotherCompanyIsRejected() {
        when(bankTransactions.findByIdAndCompanyId(55L, 1L)).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> service.reviewSuggestedCategory(55L));

        verify(bankTransactions, never()).save(any());
    }

    @Test
    void categorizationRuleCannotTargetAnAccountOutsideTheCurrentCompany() {
        when(accounts.findByIdAndCompanyId(77L, 1L)).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class,
                () -> service.createCategorizationRule("Vendor", "vendor", 1, 77L));

        verify(categorizationRules, never()).save(any());
    }

    @Test
    void categorizationRuleCannotTargetAnInactiveAccount() {
        ChartOfAccount inactiveAccount = new ChartOfAccount();
        inactiveAccount.setActive(false);
        inactiveAccount.setCategory(AccountCategory.EXPENSE);
        when(accounts.findByIdAndCompanyId(77L, 1L)).thenReturn(Optional.of(inactiveAccount));

        assertThrows(IllegalArgumentException.class,
                () -> service.createCategorizationRule("Vendor", "vendor", 1, 77L));

        verify(categorizationRules, never()).save(any());
    }

    @Test
    void categorizationRuleCannotTargetABankAccount() {
        ChartOfAccount bankTarget = new ChartOfAccount();
        bankTarget.setActive(true);
        bankTarget.setCategory(AccountCategory.BANK);
        when(accounts.findByIdAndCompanyId(77L, 1L)).thenReturn(Optional.of(bankTarget));

        assertThrows(IllegalArgumentException.class,
                () -> service.createCategorizationRule("Vendor", "vendor", 1, 77L));

        verify(categorizationRules, never()).save(any());
    }

    @Test
    void reopeningLatestCapturedSessionRecordsActorAndReason() {
        BankReconciliationSession session = completedSession(51L, true);
        UserAccount actor = new UserAccount();
        actor.setEmail("accountant@example.test");
        when(companyContext.requireCurrentRole()).thenReturn(UserRole.ACCOUNTANT);
        when(companyContext.currentUser()).thenReturn(actor);
        when(sessions.findByIdAndCompanyId(51L, 1L)).thenReturn(Optional.of(session));
        when(accounts.findLockedByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(account));
        when(sessions.findLockedByIdAndCompanyId(51L, 1L)).thenReturn(Optional.of(session));
        when(sessions.findFirstByCompanyIdAndBankAccountIdAndStatusOrderByStatementDateDescIdDesc(
                1L, 10L, BankReconciliationStatus.COMPLETED)).thenReturn(Optional.of(session));
        when(reconciliationLines.findBySessionIdOrderByIdAsc(51L)).thenReturn(List.of());
        when(sessions.save(session)).thenReturn(session);

        BankReconciliationSession reopened = service.reopenReconciliation(51L, "Corrected statement");

        assertSame(session, reopened);
        assertEquals(BankReconciliationStatus.REOPENED, session.getStatus());
        assertEquals("accountant@example.test", session.getReopenedBy());
        assertEquals("Corrected statement", session.getReopenReason());
        assertNotNull(session.getReopenedAt());
    }

    @Test
    void reopeningRejectsLegacyAndNonLatestSessions() {
        BankReconciliationSession legacy = completedSession(51L, false);
        when(companyContext.requireCurrentRole()).thenReturn(UserRole.ADMIN);
        when(sessions.findByIdAndCompanyId(51L, 1L)).thenReturn(Optional.of(legacy));
        when(accounts.findLockedByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(account));
        when(sessions.findLockedByIdAndCompanyId(51L, 1L)).thenReturn(Optional.of(legacy));

        assertThrows(IllegalStateException.class, () -> service.reopenReconciliation(51L, "Correction"));
        verify(sessions, never()).save(any(BankReconciliationSession.class));

        BankReconciliationSession completed = completedSession(51L, true);
        BankReconciliationSession later = completedSession(52L, true);
        when(sessions.findByIdAndCompanyId(51L, 1L)).thenReturn(Optional.of(completed));
        when(sessions.findLockedByIdAndCompanyId(51L, 1L)).thenReturn(Optional.of(completed));
        when(sessions.findFirstByCompanyIdAndBankAccountIdAndStatusOrderByStatementDateDescIdDesc(
                1L, 10L, BankReconciliationStatus.COMPLETED)).thenReturn(Optional.of(later));

        assertThrows(IllegalStateException.class, () -> service.reopenReconciliation(51L, "Correction"));
        verify(sessions, never()).save(any(BankReconciliationSession.class));
    }

    @Test
    void failedPaymentStatusRestorationLeavesReconciliationStateUnchanged() {
        BankReconciliationSession session = prepareReopenWithSourceDocument(
                "PAYMENT", "PENDING", 71L);
        doThrow(new IllegalStateException("Payment changed after reconciliation"))
                .when(paymentService).restoreStatusAfterReconciliationReopen(301L, PaymentStatus.PENDING);

        assertThrows(IllegalStateException.class, () -> service.reopenReconciliation(51L, "Correction"));

        assertEquals(BankReconciliationStatus.COMPLETED, session.getStatus());
        verify(sessions, never()).save(any(BankReconciliationSession.class));
        verify(journalEntries, never()).saveAll(any());
        verify(bankTransactions, never()).saveAll(any());
    }

    @Test
    void failedChequeStatusRestorationLeavesReconciliationStateUnchanged() {
        BankReconciliationSession session = prepareReopenWithSourceDocument(
                "CHEQUE", "ISSUED", 72L);
        doThrow(new IllegalStateException("Cheque changed after reconciliation"))
                .when(chequeService).restoreStatusAfterReconciliationReopen(302L, WrittenChequeStatus.ISSUED);

        assertThrows(IllegalStateException.class, () -> service.reopenReconciliation(51L, "Correction"));

        assertEquals(BankReconciliationStatus.COMPLETED, session.getStatus());
        verify(sessions, never()).save(any(BankReconciliationSession.class));
        verify(journalEntries, never()).saveAll(any());
        verify(bankTransactions, never()).saveAll(any());
    }

    private BankReconciliationSession prepareReopenWithSourceDocument(
            String documentType, String previousStatus, Long entryId) {
        BankReconciliationSession session = completedSession(51L, true);
        BankReconciliationLine line = new BankReconciliationLine();
        line.setJournalEntryId(entryId);
        line.setSourceDocumentType(documentType);
        line.setSourceDocumentId(documentType.equals("PAYMENT") ? 301L : 302L);
        line.setSourceStatusBefore(previousStatus);
        GeneralJournal journal = new GeneralJournal();
        journal.setStatus(JournalStatus.POSTED);
        JournalEntry entry = new JournalEntry();
        entry.setId(entryId);
        entry.setJournal(journal);
        entry.setAccount(account);
        entry.setCleared(true);
        when(companyContext.requireCurrentRole()).thenReturn(UserRole.ADMIN);
        when(sessions.findByIdAndCompanyId(51L, 1L)).thenReturn(Optional.of(session));
        when(accounts.findLockedByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(account));
        when(sessions.findLockedByIdAndCompanyId(51L, 1L)).thenReturn(Optional.of(session));
        when(sessions.findFirstByCompanyIdAndBankAccountIdAndStatusOrderByStatementDateDescIdDesc(
                1L, 10L, BankReconciliationStatus.COMPLETED)).thenReturn(Optional.of(session));
        when(reconciliationLines.findBySessionIdOrderByIdAsc(51L)).thenReturn(List.of(line));
        when(journalEntries.findByIdInAndJournalCompanyId(List.of(entryId), 1L)).thenReturn(List.of(entry));
        return session;
    }

    private BankReconciliationSession completedSession(Long id, boolean reopenStateCaptured) {
        BankReconciliationSession session = new BankReconciliationSession();
        session.setId(id);
        session.setCompany(company);
        session.setBankAccount(account);
        session.setStatementDate(LocalDate.of(2026, 1, 31));
        session.setStatus(BankReconciliationStatus.COMPLETED);
        session.setReopenStateCaptured(reopenStateCaptured);
        return session;
    }

    private BankCategorizationRule rule(Long id, String matchText, int priority, ChartOfAccount target) {
        BankCategorizationRule rule = new BankCategorizationRule();
        rule.setId(id);
        rule.setCompany(company);
        rule.setMatchText(matchText);
        rule.setPriority(priority);
        rule.setTargetAccount(target);
        rule.setActive(true);
        return rule;
    }

    private BankTransaction bankTransaction(Long id, String amount) {
        BankTransaction transaction = new BankTransaction();
        transaction.setId(id);
        transaction.setCompany(company);
        transaction.setBankAccount(account);
        transaction.setTransactionDate(LocalDate.of(2026, 1, 30));
        transaction.setAmount(new BigDecimal(amount));
        transaction.setDescription("Statement transaction");
        return transaction;
    }

    private String ofx(String currency, String accountId) {
        String metadata = currency == null ? "" : "<CURDEF>" + currency;
        if (accountId != null) {
            metadata += "<BANKACCTFROM><ACCTID>" + accountId + "</BANKACCTFROM>";
        }
        return "OFXHEADER:100\nDATA:OFXSGML\n<OFX><BANKMSGSRSV1><STMTRS>" + metadata
                + "<BANKTRANLIST><STMTTRN><DTPOSTED>20261001<TRNAMT>-12.50"
                + "<FITID>source-1<NAME>Shop</STMTTRN></BANKTRANLIST></STMTRS></BANKMSGSRSV1></OFX>";
    }

    @Test
    void reconciliationUsesSelectedJournalEntriesAndClearsThemAtomically() {
        GeneralJournal journal = new GeneralJournal();
        journal.setJournalDate(LocalDate.of(2026, 1, 30));
        journal.setStatus(JournalStatus.POSTED);
        journal.setReference("PAYMENT-7");
        JournalEntry deposit = new JournalEntry();
        deposit.setId(201L);
        deposit.setAccount(account);
        deposit.setJournal(journal);
        deposit.setDebit(new BigDecimal("25.00"));
        deposit.setCredit(BigDecimal.ZERO);
        JournalEntry bankFee = new JournalEntry();
        bankFee.setId(202L);
        bankFee.setAccount(account);
        bankFee.setJournal(journal);
        bankFee.setDebit(BigDecimal.ZERO);
        bankFee.setCredit(new BigDecimal("5.00"));

        when(accounts.findLockedByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(account));
        when(journalEntries.findByIdInAndJournalCompanyId(List.of(201L, 202L), 1L))
                .thenReturn(List.of(deposit, bankFee));
        when(sessions.findFirstByCompanyIdAndBankAccountIdAndStatusOrderByStatementDateDescIdDesc(
                1L, 10L, BankReconciliationStatus.COMPLETED))
                .thenReturn(Optional.empty());
        when(sessions
                .findFirstByCompanyIdAndBankAccountIdAndStatementDateLessThanEqualAndStatusOrderByStatementDateDescIdDesc(
                        1L, 10L, LocalDate.of(2026, 1, 31), BankReconciliationStatus.COMPLETED))
                .thenReturn(Optional.empty());
        when(paymentService.getStatusForReconciliation(7L)).thenReturn(PaymentStatus.PENDING);
        when(sessions.save(any(BankReconciliationSession.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BankReconciliationSession session = service.reconcile(
                10L, LocalDate.of(2026, 1, 31), new BigDecimal("120.00"), List.of(201L, 202L));

        assertEquals(new BigDecimal("100.00"), session.getOpeningBalance());
        assertEquals(new BigDecimal("20.00"), session.getTransactionTotal());
        assertEquals(new BigDecimal("120.00"), session.getEndingBalance());
        assertEquals(new BigDecimal("100.00"), session.getRegisterBalance());
        assertTrue(session.isReportLinesCaptured());
        assertTrue(deposit.isCleared());
        assertTrue(bankFee.isCleared());
        verifyNoInteractions(bankTransactions);
        verify(journalEntries).saveAll(List.of(deposit, bankFee));
        @SuppressWarnings({"rawtypes", "unchecked"})
        ArgumentCaptor<Iterable<BankReconciliationLine>> capturedLines =
                (ArgumentCaptor) ArgumentCaptor.forClass(Iterable.class);
        verify(reconciliationLines).saveAll(capturedLines.capture());
        List<BankReconciliationLine> savedLines = new java.util.ArrayList<>();
        capturedLines.getValue().forEach(savedLines::add);
        assertEquals(2, savedLines.size());
        assertEquals(201L, savedLines.get(0).getJournalEntryId());
        assertEquals(new BigDecimal("25.00"), savedLines.get(0).getAmount());
        verify(chequeService, times(2)).markClearedByJournal(journal);
        verify(paymentService).markPaymentAsCompleted(7L);
    }

    @Test
    void importedTransactionMatchesOnlyAnUnclearedSameAccountEntryWithTheExactAmount() {
        BankTransaction transaction = bankTransaction(31L, "25.00");
        GeneralJournal journal = new GeneralJournal();
        journal.setStatus(JournalStatus.POSTED);
        JournalEntry entry = new JournalEntry();
        entry.setId(41L);
        entry.setJournal(journal);
        entry.setAccount(account);
        entry.setDebit(new BigDecimal("25.00"));
        entry.setCredit(BigDecimal.ZERO);
        when(bankTransactions.findLockedByIdAndCompanyId(31L, 1L)).thenReturn(Optional.of(transaction));
        when(journalEntries.findByIdInAndJournalCompanyId(List.of(41L), 1L)).thenReturn(List.of(entry));
        when(bankTransactions.saveAndFlush(transaction)).thenReturn(transaction);

        service.matchImportedTransaction(31L, 41L);

        assertSame(entry, transaction.getMatchedJournalEntry());
        verify(bankTransactions).saveAndFlush(transaction);
    }

    @Test
    void importedTransactionRejectsAmountMismatchAndDuplicateJournalMatch() {
        BankTransaction transaction = bankTransaction(31L, "25.00");
        GeneralJournal journal = new GeneralJournal();
        journal.setStatus(JournalStatus.POSTED);
        JournalEntry entry = new JournalEntry();
        entry.setId(41L);
        entry.setJournal(journal);
        entry.setAccount(account);
        entry.setDebit(new BigDecimal("24.00"));
        entry.setCredit(BigDecimal.ZERO);
        when(bankTransactions.findLockedByIdAndCompanyId(31L, 1L)).thenReturn(Optional.of(transaction));
        when(journalEntries.findByIdInAndJournalCompanyId(List.of(41L), 1L)).thenReturn(List.of(entry));

        assertThrows(IllegalArgumentException.class, () -> service.matchImportedTransaction(31L, 41L));

        verify(bankTransactions, never()).saveAndFlush(any(BankTransaction.class));
    }

    @Test
    void importedTransactionRejectsJournalEntryAlreadyMatchedToAnotherTransaction() {
        BankTransaction transaction = bankTransaction(31L, "25.00");
        GeneralJournal journal = new GeneralJournal();
        journal.setStatus(JournalStatus.POSTED);
        JournalEntry entry = new JournalEntry();
        entry.setId(41L);
        entry.setJournal(journal);
        entry.setAccount(account);
        entry.setDebit(new BigDecimal("25.00"));
        entry.setCredit(BigDecimal.ZERO);
        when(bankTransactions.findLockedByIdAndCompanyId(31L, 1L)).thenReturn(Optional.of(transaction));
        when(journalEntries.findByIdInAndJournalCompanyId(List.of(41L), 1L)).thenReturn(List.of(entry));
        when(bankTransactions.existsByMatchedJournalEntryId(41L)).thenReturn(true);

        assertThrows(IllegalArgumentException.class, () -> service.matchImportedTransaction(31L, 41L));

        verify(bankTransactions, never()).saveAndFlush(any(BankTransaction.class));
    }

    @Test
    void reconciliationIncludesMatchedImportedTransactionsAndMarksThemReconciled() {
        BankTransaction transaction = bankTransaction(31L, "25.00");
        GeneralJournal journal = new GeneralJournal();
        journal.setJournalDate(LocalDate.of(2026, 1, 30));
        journal.setStatus(JournalStatus.POSTED);
        JournalEntry entry = new JournalEntry();
        entry.setId(41L);
        entry.setJournal(journal);
        entry.setAccount(account);
        entry.setDebit(new BigDecimal("25.00"));
        entry.setCredit(BigDecimal.ZERO);
        transaction.setMatchedJournalEntry(entry);
        when(accounts.findLockedByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(account));
        when(sessions.findFirstByCompanyIdAndBankAccountIdAndStatusOrderByStatementDateDescIdDesc(
                1L, 10L, BankReconciliationStatus.COMPLETED))
                .thenReturn(Optional.empty());
        when(bankTransactions.findByIdInAndCompanyIdAndBankAccountId(List.of(31L), 1L, 10L))
                .thenReturn(List.of(transaction));
        when(journalEntries.findByIdInAndJournalCompanyId(List.of(41L), 1L)).thenReturn(List.of(entry));
        when(sessions
                .findFirstByCompanyIdAndBankAccountIdAndStatementDateLessThanEqualAndStatusOrderByStatementDateDescIdDesc(
                        1L, 10L, LocalDate.of(2026, 1, 31), BankReconciliationStatus.COMPLETED))
                .thenReturn(Optional.empty());
        when(sessions.save(any(BankReconciliationSession.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        BankReconciliationSession session = service.reconcile(
                10L, LocalDate.of(2026, 1, 31), new BigDecimal("125.00"), List.of(), List.of(31L));

        assertTrue(transaction.isReconciled());
        assertSame(session, transaction.getReconciliationSession());
        assertTrue(entry.isCleared());
        verify(bankTransactions).saveAll(List.of(transaction));
    }

    @Test
    void reconciliationRejectsStatementDatesOutOfOrderWithoutUsingAFutureOpeningBalance() {
        BankReconciliationSession later = new BankReconciliationSession();
        later.setStatementDate(LocalDate.of(2026, 2, 28));
        when(accounts.findLockedByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(account));
        when(sessions.findFirstByCompanyIdAndBankAccountIdAndStatusOrderByStatementDateDescIdDesc(
                1L, 10L, BankReconciliationStatus.COMPLETED))
                .thenReturn(Optional.of(later));

        assertThrows(IllegalArgumentException.class, () -> service.reconcile(
                10L, LocalDate.of(2026, 1, 31), new BigDecimal("100.00"), List.of()));

        verify(sessions, never()).save(any(BankReconciliationSession.class));
    }

    @Test
    void reconciliationSnapshotKeepsTransferReferenceAndCounterparty() {
        GeneralJournal journal = new GeneralJournal();
        journal.setJournalDate(LocalDate.of(2026, 1, 30));
        journal.setStatus(JournalStatus.POSTED);
        journal.setReference("TRANSFER-15");
        journal.setNarrative("Transfer from 1001 to 1440");

        JournalEntry bankEntry = new JournalEntry();
        bankEntry.setId(203L);
        bankEntry.setAccount(account);
        bankEntry.setJournal(journal);
        bankEntry.setDebit(new BigDecimal("25.00"));
        bankEntry.setCredit(BigDecimal.ZERO);

        ChartOfAccount destination = new ChartOfAccount();
        destination.setId(11L);
        destination.setAccountName("Term Deposit");
        JournalEntry destinationEntry = new JournalEntry();
        destinationEntry.setAccount(destination);
        destinationEntry.setJournal(journal);
        journal.setEntries(List.of(bankEntry, destinationEntry));

        when(accounts.findLockedByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(account));
        when(journalEntries.findByIdInAndJournalCompanyId(List.of(203L), 1L))
                .thenReturn(List.of(bankEntry));
        when(sessions.findFirstByCompanyIdAndBankAccountIdAndStatusOrderByStatementDateDescIdDesc(
                1L, 10L, BankReconciliationStatus.COMPLETED))
                .thenReturn(Optional.empty());
        when(sessions.save(any(BankReconciliationSession.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service.reconcile(10L, LocalDate.of(2026, 1, 31),
                new BigDecimal("125.00"), List.of(203L));

        @SuppressWarnings({"rawtypes", "unchecked"})
        ArgumentCaptor<Iterable<BankReconciliationLine>> captured =
                (ArgumentCaptor) ArgumentCaptor.forClass(Iterable.class);
        verify(reconciliationLines).saveAll(captured.capture());
        BankReconciliationLine line = captured.getValue().iterator().next();
        assertEquals(BankReconciliationLineType.TRANSFER, line.getTransactionType());
        assertEquals("TRANSFER-15", line.getDocumentNumber());
        assertEquals("Term Deposit", line.getName());
    }

    @Test
    void legacyReportRecoveryUsesClearedEntriesOnlyFromTheStatementPeriod() {
        account.setOpeningBalanceDate(LocalDate.of(2026, 6, 30));
        BankReconciliationSession session = new BankReconciliationSession();
        session.setId(32L);
        session.setCompany(company);
        session.setBankAccount(account);
        session.setStatementDate(LocalDate.of(2026, 9, 30));
        session.setCompletedAt(LocalDate.of(2026, 10, 2).atTime(10, 0));

        GeneralJournal eligibleJournal = new GeneralJournal();
        eligibleJournal.setJournalDate(LocalDate.of(2026, 9, 8));
        eligibleJournal.setPostedDate(LocalDate.of(2026, 9, 8).atStartOfDay());
        eligibleJournal.setStatus(JournalStatus.POSTED);
        eligibleJournal.setReference("TRANSFER-15");
        eligibleJournal.setNarrative("Transfer from 1001 to 1440");
        JournalEntry eligible = new JournalEntry();
        eligible.setId(301L);
        eligible.setLineNumber(1);
        eligible.setAccount(account);
        eligible.setJournal(eligibleJournal);
        eligible.setCleared(true);
        eligible.setDebit(BigDecimal.ZERO);
        eligible.setCredit(new BigDecimal("25.00"));

        GeneralJournal laterJournal = new GeneralJournal();
        laterJournal.setJournalDate(LocalDate.of(2026, 9, 12));
        laterJournal.setPostedDate(LocalDate.of(2026, 10, 2).atTime(11, 16));
        laterJournal.setStatus(JournalStatus.POSTED);
        laterJournal.setReference("TRANSFER-16");
        JournalEntry postedAfterReconciliation = new JournalEntry();
        postedAfterReconciliation.setId(302L);
        postedAfterReconciliation.setLineNumber(1);
        postedAfterReconciliation.setAccount(account);
        postedAfterReconciliation.setJournal(laterJournal);
        postedAfterReconciliation.setCleared(true);
        postedAfterReconciliation.setDebit(BigDecimal.ZERO);
        postedAfterReconciliation.setCredit(new BigDecimal("25.00"));

        when(sessions.findByCompanyIdAndBankAccountIdOrderByStatementDateDescIdDesc(1L, 10L))
                .thenReturn(List.of());
        when(journalEntries.findByJournalCompanyIdAndAccountIdAndClearedAndJournalStatus(
                1L, 10L, true, JournalStatus.POSTED))
                .thenReturn(List.of(eligible, postedAfterReconciliation));

        List<BankReconciliationLine> recovered = service.recoverLegacyReportLines(session);

        assertEquals(1, recovered.size());
        assertEquals(301L, recovered.get(0).getJournalEntryId());
        assertEquals("TRANSFER-15", recovered.get(0).getDocumentNumber());
    }

    @Test
    void reconciliationRejectsAnEndingBalanceThatDoesNotTieToSelectedEntries() {
        GeneralJournal journal = new GeneralJournal();
        journal.setJournalDate(LocalDate.of(2026, 1, 30));
        journal.setStatus(JournalStatus.POSTED);
        JournalEntry entry = new JournalEntry();
        entry.setId(201L);
        entry.setAccount(account);
        entry.setJournal(journal);
        entry.setDebit(new BigDecimal("25.00"));
        entry.setCredit(BigDecimal.ZERO);

        when(accounts.findLockedByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(account));
        when(journalEntries.findByIdInAndJournalCompanyId(List.of(201L), 1L)).thenReturn(List.of(entry));
        when(sessions.findFirstByCompanyIdAndBankAccountIdAndStatusOrderByStatementDateDescIdDesc(
                1L, 10L, BankReconciliationStatus.COMPLETED))
                .thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> service.reconcile(
                10L, LocalDate.of(2026, 1, 31), new BigDecimal("126.00"), List.of(201L)));

        verify(sessions, never()).save(any());
        verify(journalEntries, never()).saveAll(any());
    }

    @Test
    void reconciliationRejectsEntriesDatedAfterTheStatement() {
        GeneralJournal futureJournal = new GeneralJournal();
        futureJournal.setJournalDate(LocalDate.of(2026, 2, 1));
        futureJournal.setStatus(JournalStatus.POSTED);
        JournalEntry entry = new JournalEntry();
        entry.setId(201L);
        entry.setAccount(account);
        entry.setJournal(futureJournal);
        entry.setDebit(new BigDecimal("25.00"));
        entry.setCredit(BigDecimal.ZERO);

        when(accounts.findLockedByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(account));
        when(journalEntries.findByIdInAndJournalCompanyId(List.of(201L), 1L)).thenReturn(List.of(entry));

        assertThrows(IllegalArgumentException.class, () -> service.reconcile(
                10L, LocalDate.of(2026, 1, 31), new BigDecimal("125.00"), List.of(201L)));

        verify(sessions, never()).save(any());
        verify(journalEntries, never()).saveAll(any());
    }

    @Test
    void reconciliationAcceptsAnEntryDatedOnTheStatementBoundary() {
        LocalDate statementDate = LocalDate.of(2026, 1, 31);
        GeneralJournal journal = new GeneralJournal();
        journal.setJournalDate(statementDate);
        journal.setStatus(JournalStatus.POSTED);
        JournalEntry entry = new JournalEntry();
        entry.setId(201L);
        entry.setAccount(account);
        entry.setJournal(journal);
        entry.setDebit(new BigDecimal("25.00"));
        entry.setCredit(BigDecimal.ZERO);
        when(accounts.findLockedByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(account));
        when(journalEntries.findByIdInAndJournalCompanyId(List.of(201L), 1L)).thenReturn(List.of(entry));
        when(sessions.findFirstByCompanyIdAndBankAccountIdAndStatusOrderByStatementDateDescIdDesc(
                1L, 10L, BankReconciliationStatus.COMPLETED)).thenReturn(Optional.empty());
        when(sessions.save(any(BankReconciliationSession.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        BankReconciliationSession session = service.reconcile(
                10L, statementDate, new BigDecimal("125.00"), List.of(201L));

        assertEquals(new BigDecimal("100.00"), session.getOpeningBalance());
        assertEquals(new BigDecimal("125.00"), session.getEndingBalance());
    }

    @Test
    void reconciliationRejectsAnImportedTransactionAfterTheStatementEvenWhenItsJournalEntryIsEarlier() {
        BankTransaction transaction = bankTransaction(31L, "25.00");
        transaction.setTransactionDate(LocalDate.of(2026, 2, 1));
        GeneralJournal journal = new GeneralJournal();
        journal.setJournalDate(LocalDate.of(2026, 1, 31));
        journal.setStatus(JournalStatus.POSTED);
        JournalEntry entry = new JournalEntry();
        entry.setId(41L);
        entry.setJournal(journal);
        entry.setAccount(account);
        entry.setDebit(new BigDecimal("25.00"));
        entry.setCredit(BigDecimal.ZERO);
        transaction.setMatchedJournalEntry(entry);
        when(accounts.findLockedByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(account));
        when(sessions.findFirstByCompanyIdAndBankAccountIdAndStatusOrderByStatementDateDescIdDesc(
                1L, 10L, BankReconciliationStatus.COMPLETED)).thenReturn(Optional.empty());
        when(bankTransactions.findByIdInAndCompanyIdAndBankAccountId(List.of(31L), 1L, 10L))
                .thenReturn(List.of(transaction));

        assertThrows(IllegalArgumentException.class, () -> service.reconcile(
                10L, LocalDate.of(2026, 1, 31), new BigDecimal("125.00"), List.of(), List.of(31L)));

        verify(sessions, never()).save(any(BankReconciliationSession.class));
    }

    @Test
    void openingBalanceUsesTheAccountInitialBalanceAndIncludesPriorSessionOnTheAsOfDate() {
        LocalDate statementDate = LocalDate.of(2026, 3, 31);
        when(accounts.findByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(account));
        when(sessions.findFirstByCompanyIdAndBankAccountIdAndStatementDateLessThanEqualAndStatusOrderByStatementDateDescIdDesc(
                1L, 10L, statementDate, BankReconciliationStatus.COMPLETED)).thenReturn(Optional.empty());

        assertEquals(new BigDecimal("100.00"), service.getOpeningBalance(10L, statementDate));

        BankReconciliationSession prior = completedSession(40L, true);
        prior.setStatementDate(statementDate);
        prior.setEndingBalance(new BigDecimal("125.00"));
        when(sessions.findFirstByCompanyIdAndBankAccountIdAndStatementDateLessThanEqualAndStatusOrderByStatementDateDescIdDesc(
                1L, 10L, statementDate, BankReconciliationStatus.COMPLETED)).thenReturn(Optional.of(prior));

        assertEquals(new BigDecimal("125.00"), service.getOpeningBalance(10L, statementDate));
    }

    @Test
    void reconciliationAllowsAnEmptyStatementWhenTheBalanceIsUnchanged() {
        when(accounts.findLockedByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(account));
        when(sessions.findFirstByCompanyIdAndBankAccountIdAndStatusOrderByStatementDateDescIdDesc(
                1L, 10L, BankReconciliationStatus.COMPLETED))
                .thenReturn(Optional.empty());
        when(sessions.save(any(BankReconciliationSession.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BankReconciliationSession session = service.reconcile(
                10L, LocalDate.of(2026, 1, 31), new BigDecimal("100.00"), List.of());

        assertEquals(BigDecimal.ZERO.setScale(2), session.getTransactionTotal());
        assertEquals(new BigDecimal("100.00"), session.getEndingBalance());
        verify(journalEntries, never()).findByIdInAndJournalCompanyId(anyList(), anyLong());
        verify(journalEntries, never()).saveAll(any());
    }
}
