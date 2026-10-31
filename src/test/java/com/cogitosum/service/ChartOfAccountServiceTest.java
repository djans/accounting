package com.cogitosum.service;

import com.cogitosum.entity.AccountType;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.JournalEntryRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
