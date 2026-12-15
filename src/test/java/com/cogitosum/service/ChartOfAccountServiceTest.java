package com.cogitosum.service;

import com.cogitosum.entity.AccountType;
import com.cogitosum.entity.AccountCategory;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.entity.JournalEntry;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.JournalEntryRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ChartOfAccountServiceTest {

    @Test
    void calculatesAsOfBalanceFromOpeningBalanceAndPostedActivitySinceOpeningDate() {
        ChartOfAccountRepository accountRepository = mock(ChartOfAccountRepository.class);
        GeneralLedgerService ledgerService = mock(GeneralLedgerService.class);
        JournalEntryRepository journalEntryRepository = mock(JournalEntryRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        when(companyContext.requireCompanyId()).thenReturn(7L);

        LocalDate openingDate = LocalDate.of(2026, 1, 1);
        LocalDate asOf = LocalDate.of(2026, 10, 18);
        ChartOfAccount bank = new ChartOfAccount();
        bank.setId(1000L);
        bank.setAccountType(AccountType.ASSET);
        bank.setOpeningBalance(new BigDecimal("35751.26"));
        bank.setOpeningBalanceDate(openingDate);

        when(journalEntryRepository.sumLedgerDebitCreditByAccountThroughDate(
                7L, List.of(JournalStatus.POSTED, JournalStatus.REVERSED), asOf))
                .thenReturn(Collections.singletonList(
                        new Object[]{1000L, new BigDecimal("3911.66"), BigDecimal.ZERO}));

        ChartOfAccountService service = new ChartOfAccountService();
        ReflectionTestUtils.setField(service, "chartOfAccountRepository", accountRepository);
        ReflectionTestUtils.setField(service, "generalLedgerService", ledgerService);
        ReflectionTestUtils.setField(service, "journalEntryRepository", journalEntryRepository);
        ReflectionTestUtils.setField(service, "companyContext", companyContext);

        Map<Long, BigDecimal> balances = service.getBalancesAsOf(List.of(bank), asOf);

        assertEquals(new BigDecimal("39662.92"), balances.get(1000L));
    }

    @Test
    void filtersInactiveAccountsFromActiveAccountSelection() {
        ChartOfAccountRepository accountRepository = mock(ChartOfAccountRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        when(companyContext.requireCompanyId()).thenReturn(7L);
        when(accountRepository.findByCompanyIdAndIsActiveOrderByAccountNumberAsc(7L, true))
                .thenReturn(List.of(new ChartOfAccount()));
        ChartOfAccountService service = service(accountRepository, companyContext);

        assertEquals(1, service.getActiveAccounts().size());
    }

    @Test
    void rejectsNonCadCurrenciesWhenCreatingOrUpdatingAccounts() {
        ChartOfAccountRepository accountRepository = mock(ChartOfAccountRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        when(companyContext.requireCompanyId()).thenReturn(7L);
        ChartOfAccountService service = service(accountRepository, companyContext);
        ChartOfAccount invalid = account(null);
        invalid.setCurrency("USD");

        assertThrows(IllegalArgumentException.class, () -> service.createAccount(invalid));
        verify(accountRepository, never()).save(any(ChartOfAccount.class));

        ChartOfAccount existing = account(8L);
        when(accountRepository.findByIdAndCompanyId(8L, 7L)).thenReturn(Optional.of(existing));
        assertThrows(IllegalArgumentException.class, () -> service.updateAccount(8L, invalid));
        verify(accountRepository, never()).save(any(ChartOfAccount.class));
    }

    @Test
    void defaultsNewAccountsToCad() {
        ChartOfAccountRepository accountRepository = mock(ChartOfAccountRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        when(companyContext.requireCompanyId()).thenReturn(7L);
        when(accountRepository.save(any(ChartOfAccount.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        ChartOfAccountService service = service(accountRepository, companyContext);
        ChartOfAccount account = account(null);

        ChartOfAccount created = service.createAccount(account);

        assertEquals("CAD", created.getCurrency());
    }

    @Test
    void storesOnlyTheHashOfAnOptionalBankStatementAccountIdentifier() {
        ChartOfAccountRepository accountRepository = mock(ChartOfAccountRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        when(companyContext.requireCompanyId()).thenReturn(7L);
        when(accountRepository.save(any(ChartOfAccount.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        ChartOfAccountService service = service(accountRepository, companyContext);
        ChartOfAccount bank = account(null);
        bank.setCategory(AccountCategory.BANK);
        bank.setBankStatementAccountId("  ACCT-123  ");

        ChartOfAccount created = service.createAccount(bank);

        assertEquals(BankStatementAccountIdentity.hash("ACCT-123"), created.getBankStatementAccountIdHash());
        assertEquals("  ACCT-123  ", created.getBankStatementAccountId());
    }

    @Test
    void preservesOrExplicitlyClearsTheConfiguredStatementAccountIdentifier() {
        ChartOfAccountRepository accountRepository = mock(ChartOfAccountRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        when(companyContext.requireCompanyId()).thenReturn(7L);
        ChartOfAccount existing = account(8L);
        existing.setCategory(AccountCategory.BANK);
        existing.setBankStatementAccountIdHash(BankStatementAccountIdentity.hash("ACCT-123"));
        when(accountRepository.findByIdAndCompanyId(8L, 7L)).thenReturn(Optional.of(existing));
        when(accountRepository.findByCompanyIdAndAccountNumber(7L, "8")).thenReturn(Optional.empty());
        when(accountRepository.save(any(ChartOfAccount.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        ChartOfAccountService service = service(accountRepository, companyContext);
        ChartOfAccount replacement = account(null);
        replacement.setCategory(AccountCategory.BANK);

        service.updateAccount(8L, replacement);
        assertEquals(BankStatementAccountIdentity.hash("ACCT-123"), existing.getBankStatementAccountIdHash());

        service.updateAccount(8L, replacement, true);
        assertNull(existing.getBankStatementAccountIdHash());
    }

    @Test
    void preventsParentCyclesAndCrossCompanyParents() {
        ChartOfAccountRepository accountRepository = mock(ChartOfAccountRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        when(companyContext.requireCompanyId()).thenReturn(7L);
        ChartOfAccount root = account(1L);
        ChartOfAccount child = account(2L);
        child.setParentAccount(root);
        when(accountRepository.findByIdAndCompanyId(1L, 7L)).thenReturn(Optional.of(root));
        when(accountRepository.findByIdAndCompanyId(2L, 7L)).thenReturn(Optional.of(child));
        ChartOfAccountService service = service(accountRepository, companyContext);
        ChartOfAccount replacement = account(null);
        replacement.setParentAccount(child);

        assertThrows(IllegalArgumentException.class, () -> service.updateAccount(1L, replacement));

        ChartOfAccount outsider = account(3L);
        when(accountRepository.findByIdAndCompanyId(3L, 7L)).thenReturn(Optional.empty());
        replacement.setParentAccount(outsider);
        assertThrows(IllegalArgumentException.class, () -> service.createAccount(replacement));
        verify(accountRepository, never()).save(any(ChartOfAccount.class));
    }

    @Test
    void deleteDeactivatesAccountsAndPreservesTheirReferences() {
        ChartOfAccountRepository accountRepository = mock(ChartOfAccountRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        when(companyContext.requireCompanyId()).thenReturn(7L);
        ChartOfAccount account = account(8L);
        account.setActive(true);
        JournalEntry historicalEntry = new JournalEntry();
        historicalEntry.setAccount(account);
        when(accountRepository.findByIdAndCompanyId(8L, 7L)).thenReturn(Optional.of(account));
        ChartOfAccountService service = service(accountRepository, companyContext);

        service.deleteAccount(8L);

        assertFalse(account.getActive());
        assertSame(account, historicalEntry.getAccount());
        verify(accountRepository).save(account);
        verify(accountRepository, never()).delete(account);
    }

    private ChartOfAccountService service(
            ChartOfAccountRepository accountRepository, CurrentCompanyContext companyContext) {
        ChartOfAccountService service = new ChartOfAccountService();
        ReflectionTestUtils.setField(service, "chartOfAccountRepository", accountRepository);
        ReflectionTestUtils.setField(service, "generalLedgerService", mock(GeneralLedgerService.class));
        ReflectionTestUtils.setField(service, "journalEntryRepository", mock(JournalEntryRepository.class));
        ReflectionTestUtils.setField(service, "companyContext", companyContext);
        return service;
    }

    private ChartOfAccount account(Long id) {
        ChartOfAccount account = new ChartOfAccount();
        account.setId(id);
        account.setAccountNumber(id == null ? "9999" : id.toString());
        account.setAccountType(AccountType.ASSET);
        account.setActive(true);
        return account;
    }
}
