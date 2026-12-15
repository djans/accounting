package com.cogitosum.service;

import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.AccountType;
import com.cogitosum.entity.Company;
import com.cogitosum.entity.GeneralLedger;
import com.cogitosum.entity.JournalEntry;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.entity.TaxAgency;
import com.cogitosum.entity.TaxItem;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.CustomerRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import com.cogitosum.repository.GeneralLedgerRepository;
import com.cogitosum.repository.TaxAgencyRepository;
import com.cogitosum.repository.TaxItemRepository;
import com.cogitosum.repository.VendorRepository;
import com.cogitosum.service.GeneralLedgerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;

@ExtendWith(MockitoExtension.class)
class GeneralJournalServicePostedDateTest {

    @Mock private GeneralJournalRepository journalRepository;
    @Mock private GeneralLedgerRepository ledgerRepository;
    @Mock private ChartOfAccountRepository accountRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private VendorRepository vendorRepository;
    @Mock private TaxAgencyRepository taxAgencyRepository;
    @Mock private TaxItemRepository taxItemRepository;
    @Mock private GeneralLedgerService ledgerService;
    @Mock private FiscalYearService fiscalYearService;
    @Mock private CurrentCompanyContext companyContext;

    private GeneralJournalService service;
    private Company company;

    @BeforeEach
    void setUp() {
        service = new GeneralJournalService();
        ReflectionTestUtils.setField(service, "generalJournalRepository", journalRepository);
        ReflectionTestUtils.setField(service, "generalLedgerRepository", ledgerRepository);
        ReflectionTestUtils.setField(service, "generalLedgerService", ledgerService);
        ReflectionTestUtils.setField(service, "chartOfAccountRepository", accountRepository);
        ReflectionTestUtils.setField(service, "customerRepository", customerRepository);
        ReflectionTestUtils.setField(service, "vendorRepository", vendorRepository);
        ReflectionTestUtils.setField(service, "taxAgencyRepository", taxAgencyRepository);
        ReflectionTestUtils.setField(service, "taxItemRepository", taxItemRepository);
        ReflectionTestUtils.setField(service, "fiscalYearService", fiscalYearService);
        ReflectionTestUtils.setField(service, "companyContext", companyContext);
        company = new Company();
        company.setPostedJournalEditingEnabled(true);
        lenient().when(companyContext.requireCompany()).thenReturn(company);
        lenient().when(companyContext.requireCompanyId()).thenReturn(7L);
        lenient().when(fiscalYearService.lockOpenFiscalYearForPosting(any(LocalDate.class))).thenReturn(true);
        lenient().when(accountRepository.findByIdAndCompanyId(anyLong(), eq(7L)))
                .thenAnswer(invocation -> Optional.of(account(invocation.getArgument(0))));
    }

    @Test
    void changesOnlyTheDateOfAPostedJournalInAnOpenPeriod() {
        LocalDate originalDate = LocalDate.of(2026, 9, 29);
        LocalDate newDate = LocalDate.of(2026, 9, 30);
        GeneralJournal journal = postedJournal(originalDate);
        JournalEntry originalEntry = journal.getEntries().get(0);
        when(journalRepository.findLockedByIdAndCompanyId(41L, 7L)).thenReturn(Optional.of(journal));
        lenient().when(fiscalYearService.isLocked(originalDate)).thenReturn(false);
        lenient().when(fiscalYearService.isLocked(newDate)).thenReturn(false);
        lenient().when(fiscalYearService.isInOpenFiscalYear(newDate)).thenReturn(true);
        when(journalRepository.save(journal)).thenReturn(journal);

        GeneralJournalService.PostedJournalDateChange change =
                service.updatePostedJournalDate(41L, newDate);

        assertEquals(originalDate, change.previousDate());
        assertEquals(newDate, change.newDate());
        assertEquals(newDate, journal.getJournalDate());
        assertEquals("JL-41", journal.getJournalNumber());
        assertEquals("Original narrative", journal.getNarrative());
        assertEquals("SOURCE-41", journal.getReference());
        assertEquals(JournalStatus.POSTED, journal.getStatus());
        assertEquals(LocalDateTime.of(2026, 9, 29, 12, 0), journal.getPostedDate());
        assertSame(originalEntry, journal.getEntries().get(0));
        verify(journalRepository).save(journal);
    }

    @Test
    void refusesDateOnlyUpdateForNonPostedJournals() {
        GeneralJournal journal = postedJournal(LocalDate.of(2026, 9, 29));
        journal.setStatus(JournalStatus.DRAFT);
        when(journalRepository.findLockedByIdAndCompanyId(41L, 7L)).thenReturn(Optional.of(journal));

        assertThrows(IllegalStateException.class,
                () -> service.updatePostedJournalDate(41L, LocalDate.of(2026, 9, 30)));

        verify(journalRepository, never()).save(journal);
    }

    @Test
    void refusesPostingOnEitherBoundaryOfAClosedFiscalYear() {
        GeneralJournal journal = new GeneralJournal();
        journal.setId(41L);
        journal.setStatus(JournalStatus.DRAFT);
        journal.setEntries(List.of(new JournalEntry(), new JournalEntry()));
        when(journalRepository.findLockedByIdAndCompanyId(41L, 7L)).thenReturn(Optional.of(journal));
        LocalDate start = LocalDate.of(2025, 1, 1);
        LocalDate end = LocalDate.of(2025, 12, 31);
        when(fiscalYearService.isLocked(start)).thenReturn(true);
        when(fiscalYearService.isLocked(end)).thenReturn(true);
        when(fiscalYearService.lockOpenFiscalYearForPosting(start)).thenReturn(false);
        when(fiscalYearService.lockOpenFiscalYearForPosting(end)).thenReturn(false);

        journal.setJournalDate(start);
        assertThrows(IllegalStateException.class, () -> service.postJournal(41L, "tester"));
        journal.setJournalDate(end);
        assertThrows(IllegalStateException.class, () -> service.postJournal(41L, "tester"));

        verifyNoInteractions(ledgerRepository);
        verify(journalRepository, never()).save(journal);
    }

    @Test
    void postsOnlyWithinAnOpenFiscalYearAndUpdatesTheLedger() {
        LocalDate date = LocalDate.of(2025, 6, 15);
        GeneralJournal journal = draftJournal(date);
        GeneralLedger debitLedger = ledger(account(11L), "0.00", "0.00");
        GeneralLedger creditLedger = ledger(account(12L), "0.00", "0.00");
        when(journalRepository.findLockedByIdAndCompanyId(41L, 7L)).thenReturn(Optional.of(journal));
        lenient().when(fiscalYearService.isLocked(date)).thenReturn(false);
        lenient().when(fiscalYearService.isInOpenFiscalYear(date)).thenReturn(true);
        when(ledgerRepository.findByCompanyIdAndAccountId(7L, 11L)).thenReturn(Optional.of(debitLedger));
        when(ledgerRepository.findByCompanyIdAndAccountId(7L, 12L)).thenReturn(Optional.of(creditLedger));
        when(journalRepository.save(journal)).thenReturn(journal);

        GeneralJournal posted = service.postJournal(41L, "tester");

        assertSame(journal, posted);
        assertEquals(JournalStatus.POSTED, journal.getStatus());
        assertEquals("tester", journal.getPostedBy());
        assertEquals(new BigDecimal("100.00"), debitLedger.getDebitBalance());
        assertEquals(new BigDecimal("100.00"), creditLedger.getCreditBalance());
        verify(journalRepository).save(journal);
        verify(journalRepository).findLockedByIdAndCompanyId(41L, 7L);
    }

    @Test
    void repeatedPostingCannotApplyLedgerMovementsTwice() {
        LocalDate date = LocalDate.of(2025, 6, 15);
        GeneralJournal journal = draftJournal(date);
        GeneralLedger debitLedger = ledger(account(11L), "0.00", "0.00");
        GeneralLedger creditLedger = ledger(account(12L), "0.00", "0.00");
        when(journalRepository.findLockedByIdAndCompanyId(41L, 7L)).thenReturn(Optional.of(journal));
        lenient().when(fiscalYearService.isLocked(date)).thenReturn(false);
        lenient().when(fiscalYearService.isInOpenFiscalYear(date)).thenReturn(true);
        when(ledgerRepository.findByCompanyIdAndAccountId(7L, 11L)).thenReturn(Optional.of(debitLedger));
        when(ledgerRepository.findByCompanyIdAndAccountId(7L, 12L)).thenReturn(Optional.of(creditLedger));
        when(journalRepository.save(journal)).thenReturn(journal);

        service.postJournal(41L, "tester");
        assertThrows(IllegalArgumentException.class, () -> service.postJournal(41L, "tester-again"));

        assertEquals(new BigDecimal("100.00"), debitLedger.getDebitBalance());
        assertEquals(new BigDecimal("100.00"), creditLedger.getCreditBalance());
        verify(ledgerRepository, times(2)).save(any(GeneralLedger.class));
        verify(journalRepository, times(2)).findLockedByIdAndCompanyId(41L, 7L);
    }

    @Test
    void repeatedReversalCannotCreateAnotherReversalAndKeepsTaxSnapshots() {
        LocalDate date = LocalDate.of(2025, 6, 15);
        GeneralJournal original = postedJournal(date);
        original.setReference("MANUAL-41");
        original.getEntries().clear();
        JournalEntry debit = entry(account(11L), "100.00", "0.00");
        TaxItem taxItem = new TaxItem();
        taxItem.setId(73L);
        debit.setTaxItem(taxItem);
        debit.setTaxRateSnapshot(new BigDecimal("0.05000"));
        debit.setTaxSalesReturnLineSnapshot("105");
        debit.setTaxAgencySnapshotId(70L);
        JournalEntry credit = entry(account(12L), "0.00", "100.00");
        original.getEntries().addAll(List.of(debit, credit));
        GeneralJournal[] createdReversal = new GeneralJournal[1];
        GeneralLedger debitLedger = ledger(account(11L), "0.00", "0.00");
        GeneralLedger creditLedger = ledger(account(12L), "0.00", "0.00");
        when(journalRepository.findLockedByIdAndCompanyId(41L, 7L)).thenReturn(Optional.of(original));
        when(journalRepository.findLockedByIdAndCompanyId(42L, 7L))
                .thenAnswer(invocation -> Optional.of(createdReversal[0]));
        when(journalRepository.save(any(GeneralJournal.class))).thenAnswer(invocation -> {
            GeneralJournal saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(42L);
                createdReversal[0] = saved;
            }
            return saved;
        });
        when(taxItemRepository.findByIdAndCompanyId(73L, 7L)).thenReturn(Optional.of(taxItem));
        lenient().when(fiscalYearService.isLocked(date)).thenReturn(false);
        lenient().when(fiscalYearService.isInOpenFiscalYear(date)).thenReturn(true);
        when(ledgerRepository.findByCompanyIdAndAccountId(7L, 11L)).thenReturn(Optional.of(debitLedger));
        when(ledgerRepository.findByCompanyIdAndAccountId(7L, 12L)).thenReturn(Optional.of(creditLedger));

        GeneralJournal postedReversal = service.reverseJournal(41L, "Correction", date, "accountant");

        assertEquals(42L, postedReversal.getId());
        assertEquals("accountant", postedReversal.getPostedBy());
        assertEquals(new BigDecimal("0.05000"), postedReversal.getEntries().getFirst().getTaxRateSnapshot());
        assertEquals("105", postedReversal.getEntries().getFirst().getTaxSalesReturnLineSnapshot());
        assertEquals(70L, postedReversal.getEntries().getFirst().getTaxAgencySnapshotId());
        assertEquals(JournalStatus.REVERSED, original.getStatus());
        assertThrows(IllegalArgumentException.class,
                () -> service.reverseJournal(41L, "Duplicate reversal", date, "accountant"));

        assertEquals(new BigDecimal("100.00"), debitLedger.getCreditBalance());
        assertEquals(new BigDecimal("100.00"), creditLedger.getDebitBalance());
        verify(journalRepository, times(2)).findLockedByIdAndCompanyId(41L, 7L);
    }

    @Test
    void alwaysCreatesNewJournalsAsDraftRegardlessOfSuppliedStatus() {
        when(journalRepository.save(any(GeneralJournal.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        for (JournalStatus suppliedStatus : JournalStatus.values()) {
            GeneralJournal journal = draftJournal(LocalDate.of(2025, 6, 15));
            journal.setId(999L);
            journal.setJournalNumber("client-number");
            journal.setStatus(suppliedStatus);
            journal.setPostedDate(LocalDateTime.now());
            journal.setPostedBy("client-actor");

            GeneralJournal saved = service.createJournal(journal);

            assertSame(journal, saved);
            assertEquals(null, saved.getId());
            assertEquals(JournalStatus.DRAFT, saved.getStatus());
            assertEquals(null, saved.getPostedDate());
            assertEquals(null, saved.getPostedBy());
        }
    }

    @Test
    void refusesInvalidLineAmountsAndInactiveAccountsBeforePersisting() {
        List<List<JournalEntry>> invalidCases = new ArrayList<>();
        invalidCases.add(List.of(
                entry(account(11L), "-1.00", "0.00"),
                entry(account(12L), "0.00", "-1.00")));
        invalidCases.add(List.of(
                entry(account(11L), "1.00", "1.00"),
                entry(account(12L), "0.00", "2.00")));
        invalidCases.add(List.of(
                entry(account(11L), "0.00", "0.00"),
                entry(account(12L), "0.00", "0.00")));
        invalidCases.add(List.of(entry(account(11L), "10.00", "0.00")));
        invalidCases.add(List.of(
                entry(account(11L), "1.001", "0.00"),
                entry(account(12L), "0.00", "1.001")));

        for (List<JournalEntry> invalidEntries : invalidCases) {
            GeneralJournal invalid = new GeneralJournal();
            invalid.setEntries(invalidEntries);
            assertThrows(IllegalArgumentException.class, () -> service.createJournal(invalid));
        }

        ChartOfAccount inactive = account(11L);
        inactive.setActive(false);
        when(accountRepository.findByIdAndCompanyId(11L, 7L)).thenReturn(Optional.of(inactive));
        GeneralJournal inactiveAccountJournal = draftJournal(LocalDate.of(2025, 6, 15));
        assertThrows(IllegalArgumentException.class, () -> service.createJournal(inactiveAccountJournal));
        verify(journalRepository, never()).save(any(GeneralJournal.class));
    }

    @Test
    void identifiesAllGeneratedJournalReferencePrefixesAsSystemLinked() {
        for (String reference : List.of(
                "CARD-SETTLEMENT-2026-01",
                "SUPPLIER-CREDIT-12",
                "SUPPLIER-CREDIT-REFUND-13",
                "CREDIT-NOTE-REFUND-14")) {
            GeneralJournal generated = new GeneralJournal();
            generated.setReference(reference);
            assertFalse(service.isDirectlyEntered(generated), reference);
        }
    }

    @Test
    void snapshotsTaxConfigurationForNewJournalLinesAndKeepsItForReversals() {
        TaxAgency agency = new TaxAgency();
        agency.setId(70L);
        ChartOfAccount payable = account(71L);
        ChartOfAccount itc = account(72L);
        TaxItem taxItem = new TaxItem();
        taxItem.setId(73L);
        taxItem.setRate(new BigDecimal("0.05000"));
        taxItem.setForSales(true);
        taxItem.setForPurchases(false);
        taxItem.setSalesReturnLine("105");
        taxItem.setPurchaseReturnLine("106");
        taxItem.setAgency(agency);
        taxItem.setPayableAccount(payable);
        taxItem.setItcAccount(itc);
        when(taxItemRepository.findByIdAndCompanyId(73L, 7L)).thenReturn(Optional.of(taxItem));

        GeneralJournal journal = draftJournal(LocalDate.of(2025, 6, 15));
        journal.getEntries().getFirst().setTaxItem(taxItem);
        when(journalRepository.save(any(GeneralJournal.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service.createJournal(journal);

        JournalEntry entry = journal.getEntries().getFirst();
        assertEquals(new BigDecimal("0.05000"), entry.getTaxRateSnapshot());
        assertEquals(Boolean.TRUE, entry.getTaxForSalesSnapshot());
        assertEquals(Boolean.FALSE, entry.getTaxForPurchasesSnapshot());
        assertEquals("105", entry.getTaxSalesReturnLineSnapshot());
        assertEquals(70L, entry.getTaxAgencySnapshotId());
        assertEquals(71L, entry.getTaxPayableAccountSnapshotId());
        assertEquals(72L, entry.getTaxItcAccountSnapshotId());
    }

    @Test
    void refusesPostingBeforeAfterOrWithoutAnOpenFiscalYearWithoutSideEffects() {
        GeneralJournal journal = draftJournal(LocalDate.of(2025, 1, 1));
        when(journalRepository.findLockedByIdAndCompanyId(41L, 7L)).thenReturn(Optional.of(journal));
        for (LocalDate date : List.of(
                LocalDate.of(2024, 12, 31),
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2030, 6, 15))) {
            journal.setJournalDate(date);
            lenient().when(fiscalYearService.isLocked(date)).thenReturn(false);
            lenient().when(fiscalYearService.isInOpenFiscalYear(date)).thenReturn(false);
            when(fiscalYearService.lockOpenFiscalYearForPosting(date)).thenReturn(false);

            assertThrows(IllegalStateException.class, () -> service.postJournal(41L, "tester"));
        }

        verifyNoInteractions(ledgerRepository);
        verify(journalRepository, never()).save(journal);
    }

    @Test
    void refusesChangingPostedJournalDateToOutsideAnOpenFiscalYear() {
        LocalDate originalDate = LocalDate.of(2025, 6, 15);
        LocalDate replacementDate = LocalDate.of(2026, 1, 1);
        GeneralJournal journal = postedJournal(originalDate);
        when(journalRepository.findLockedByIdAndCompanyId(41L, 7L)).thenReturn(Optional.of(journal));
        lenient().when(fiscalYearService.isLocked(originalDate)).thenReturn(false);
        lenient().when(fiscalYearService.isLocked(replacementDate)).thenReturn(false);
        lenient().when(fiscalYearService.isInOpenFiscalYear(replacementDate)).thenReturn(false);
        when(fiscalYearService.lockOpenFiscalYearForPosting(replacementDate)).thenReturn(false);

        assertThrows(IllegalStateException.class,
                () -> service.updatePostedJournalDate(41L, replacementDate));

        assertEquals(originalDate, journal.getJournalDate());
        verify(journalRepository, never()).save(journal);
    }

    @Test
    void refusesFullPostedJournalUpdateToDateOutsideAnOpenFiscalYear() {
        LocalDate originalDate = LocalDate.of(2025, 6, 15);
        LocalDate replacementDate = LocalDate.of(2026, 1, 1);
        GeneralJournal journal = postedJournal(originalDate);
        when(journalRepository.findLockedByIdAndCompanyId(41L, 7L)).thenReturn(Optional.of(journal));
        lenient().when(fiscalYearService.isLocked(originalDate)).thenReturn(false);
        lenient().when(fiscalYearService.isLocked(replacementDate)).thenReturn(false);
        lenient().when(fiscalYearService.isInOpenFiscalYear(replacementDate)).thenReturn(false);
        when(fiscalYearService.lockOpenFiscalYearForPosting(replacementDate)).thenReturn(false);
        GeneralJournal replacement = new GeneralJournal();
        replacement.setJournalDate(replacementDate);

        assertThrows(IllegalStateException.class, () -> service.updateJournal(41L, replacement));

        verifyNoInteractions(ledgerRepository);
        verify(journalRepository, never()).save(journal);
    }

    @Test
    void refusesChangingDatesInClosedFiscalYears() {
        LocalDate originalDate = LocalDate.of(2026, 9, 29);
        GeneralJournal journal = postedJournal(originalDate);
        when(journalRepository.findLockedByIdAndCompanyId(41L, 7L)).thenReturn(Optional.of(journal));
        when(fiscalYearService.isLocked(originalDate)).thenReturn(true);
        when(fiscalYearService.lockOpenFiscalYearForPosting(originalDate)).thenReturn(false);

        assertThrows(IllegalStateException.class,
                () -> service.updatePostedJournalDate(41L, LocalDate.of(2026, 9, 30)));

        assertEquals(originalDate, journal.getJournalDate());
        verify(journalRepository, never()).save(journal);
    }

    @Test
    void refusesPostedJournalChangesWhenCompanyFlagIsDisabled() {
        company.setPostedJournalEditingEnabled(false);
        GeneralJournal journal = postedJournal(LocalDate.of(2026, 9, 29));
        when(journalRepository.findLockedByIdAndCompanyId(41L, 7L)).thenReturn(Optional.of(journal));
        GeneralJournal replacement = new GeneralJournal();
        replacement.setJournalDate(LocalDate.of(2026, 9, 30));

        assertThrows(IllegalStateException.class,
                () -> service.updatePostedJournalDate(41L, replacement.getJournalDate()));
        assertThrows(IllegalStateException.class, () -> service.updateJournal(41L, replacement));

        verify(journalRepository, never()).save(journal);
        verifyNoInteractions(ledgerRepository);
    }

    @Test
    void identifiesManuallyEnteredJournalsForCopy() {
        assertTrue(service.isDirectlyEntered(new GeneralJournal()));

        GeneralJournal generated = new GeneralJournal();
        generated.setReference("CARD-CHARGE-17");
        assertFalse(service.isDirectlyEntered(generated));

        generated.setReference("Reversal of JL-41");
        assertFalse(service.isDirectlyEntered(generated));
    }

    @Test
    void refusesToEditReconciledSourceLinkedJournals() {
        LocalDate journalDate = LocalDate.of(2026, 9, 29);
        GeneralJournal journal = postedJournal(journalDate);
        journal.setReference("TRANSFER-15");
        ChartOfAccount oldDebitAccount = account(11L);
        ChartOfAccount oldCreditAccount = account(12L);
        ChartOfAccount newDebitAccount = account(13L);
        ChartOfAccount newCreditAccount = account(14L);
        JournalEntry clearedDebit = entry(oldDebitAccount, "100.00", "0.00");
        clearedDebit.setCleared(true);
        JournalEntry oldCredit = entry(oldCreditAccount, "0.00", "100.00");
        journal.getEntries().clear();
        journal.getEntries().add(clearedDebit);
        journal.getEntries().add(oldCredit);

        when(journalRepository.findLockedByIdAndCompanyId(41L, 7L)).thenReturn(Optional.of(journal));

        GeneralJournal replacement = new GeneralJournal();
        replacement.setJournalDate(journalDate);
        replacement.setNarrative("Corrected transfer");
        replacement.setReference("TRANSFER-15-CORRECTED");
        replacement.getEntries().add(entry(account(13L), "150.00", "0.00"));
        replacement.getEntries().add(entry(account(14L), "0.00", "150.00"));

        assertThrows(IllegalStateException.class, () -> service.updateJournal(41L, replacement));

        assertEquals("Original narrative", journal.getNarrative());
        assertEquals("TRANSFER-15", journal.getReference());
        assertEquals(JournalStatus.POSTED, journal.getStatus());
        assertEquals(2, journal.getEntries().size());
        assertTrue(journal.getEntries().getFirst().isCleared());
        verifyNoInteractions(ledgerRepository);
        verify(journalRepository, never()).save(journal);
    }

    @Test
    void refusesFullUpdateWhenThePostedJournalIsInAClosedFiscalYear() {
        LocalDate closedDate = LocalDate.of(2026, 9, 29);
        GeneralJournal journal = postedJournal(closedDate);
        when(journalRepository.findLockedByIdAndCompanyId(41L, 7L)).thenReturn(Optional.of(journal));
        when(fiscalYearService.isLocked(closedDate)).thenReturn(true);
        when(fiscalYearService.lockOpenFiscalYearForPosting(closedDate)).thenReturn(false);

        GeneralJournal replacement = new GeneralJournal();
        replacement.setJournalDate(closedDate);

        assertThrows(IllegalStateException.class, () -> service.updateJournal(41L, replacement));

        verifyNoInteractions(ledgerRepository);
        verify(journalRepository, never()).save(journal);
    }

    private GeneralJournal postedJournal(LocalDate date) {
        GeneralJournal journal = new GeneralJournal();
        journal.setId(41L);
        journal.setJournalNumber("JL-41");
        journal.setJournalDate(date);
        journal.setNarrative("Original narrative");
        journal.setReference("SOURCE-41");
        journal.setStatus(JournalStatus.POSTED);
        journal.setPostedDate(LocalDateTime.of(2026, 9, 29, 12, 0));
        journal.getEntries().add(new JournalEntry());
        return journal;
    }

    private GeneralJournal draftJournal(LocalDate date) {
        GeneralJournal journal = new GeneralJournal();
        journal.setId(41L);
        journal.setJournalDate(date);
        journal.setStatus(JournalStatus.DRAFT);
        journal.getEntries().add(entry(account(11L), "100.00", "0.00"));
        journal.getEntries().add(entry(account(12L), "0.00", "100.00"));
        return journal;
    }

    private ChartOfAccount account(Long id) {
        ChartOfAccount account = new ChartOfAccount();
        account.setId(id);
        account.setAccountType(AccountType.ASSET);
        account.setActive(true);
        return account;
    }

    private JournalEntry entry(ChartOfAccount account, String debit, String credit) {
        JournalEntry entry = new JournalEntry();
        entry.setAccount(account);
        entry.setDebit(new BigDecimal(debit));
        entry.setCredit(new BigDecimal(credit));
        return entry;
    }

    private GeneralLedger ledger(ChartOfAccount account, String debit, String credit) {
        GeneralLedger ledger = new GeneralLedger();
        ledger.setAccount(account);
        ledger.setDebitBalance(new BigDecimal(debit));
        ledger.setCreditBalance(new BigDecimal(credit));
        return ledger;
    }
}
