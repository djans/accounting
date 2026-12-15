package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.CardLiabilitySettlementRepository;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.GeneralJournalRepository;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CardLiabilitySettlementServiceTest {
    @Mock private CardLiabilitySettlementRepository settlements;
    @Mock private ChartOfAccountRepository accounts;
    @Mock private GeneralJournalRepository journals;
    @Mock private GeneralJournalService journalService;
    @Mock private CurrentCompanyContext companyContext;

    private CardLiabilitySettlementService service;
    private Company company;
    private ChartOfAccount card;
    private ChartOfAccount bank;

    @BeforeEach
    void setUp() {
        service = new CardLiabilitySettlementService(settlements, accounts, journals, journalService, companyContext);
        company = new Company();
        company.setId(1L);
        card = account(10L, AccountType.LIABILITY);
        bank = account(11L, AccountType.ASSET);
    }

    @Test
    void settlementPostsBalancedBankToLiabilityJournalOnly() {
        when(companyContext.requireCompanyId()).thenReturn(1L);
        when(companyContext.requireCompany()).thenReturn(company);
        UserAccount actor = new UserAccount();
        actor.setEmail("treasury-operator@example.test");
        when(companyContext.currentUser()).thenReturn(actor);
        when(accounts.findLockedByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(card));
        when(accounts.findLockedByIdAndCompanyId(11L, 1L)).thenReturn(Optional.of(bank));
        when(settlements.findByCompanyIdAndCardAccountIdAndStatementReference(1L, 10L, "STMT-1"))
                .thenReturn(Optional.empty());
        when(journals.findAllByCompanyId(1L)).thenReturn(List.of(postedCardCharge(card, "50.00")));
        when(journalService.createJournal(any(GeneralJournal.class))).thenAnswer(invocation -> {
            GeneralJournal journal = invocation.getArgument(0);
            journal.setId(20L);
            return journal;
        });
        when(journalService.postJournal(20L, "treasury-operator@example.test")).thenAnswer(invocation -> {
            GeneralJournal journal = new GeneralJournal();
            journal.setId(21L);
            journal.setStatus(JournalStatus.POSTED);
            return journal;
        });
        when(settlements.save(any(CardLiabilitySettlement.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CardLiabilitySettlement saved = service.settle(10L, 11L, LocalDate.of(2026, 3, 10),
                new BigDecimal("30.00"), " STMT-1 ");

        ArgumentCaptor<GeneralJournal> journalCaptor = ArgumentCaptor.forClass(GeneralJournal.class);
        verify(journalService).createJournal(journalCaptor.capture());
        GeneralJournal journal = journalCaptor.getValue();
        assertEquals(2, journal.getEntries().size());
        assertEquals(new BigDecimal("30.00"), journal.getEntries().get(0).getDebit());
        assertEquals(BigDecimal.ZERO, journal.getEntries().get(0).getCredit());
        assertEquals(BigDecimal.ZERO, journal.getEntries().get(1).getDebit());
        assertEquals(new BigDecimal("30.00"), journal.getEntries().get(1).getCredit());
        assertEquals(new BigDecimal("30.00"), saved.getAmount());
        assertEquals("STMT-1", saved.getStatementReference());
        verify(journalService).postJournal(20L, "treasury-operator@example.test");
    }

    @Test
    void rejectsSettlementAboveOutstandingLiabilityBeforeCreatingJournal() {
        when(companyContext.requireCompanyId()).thenReturn(1L);
        when(accounts.findLockedByIdAndCompanyId(10L, 1L)).thenReturn(Optional.of(card));
        when(accounts.findLockedByIdAndCompanyId(11L, 1L)).thenReturn(Optional.of(bank));
        when(settlements.findByCompanyIdAndCardAccountIdAndStatementReference(1L, 10L, "STMT-2"))
                .thenReturn(Optional.empty());
        when(journals.findAllByCompanyId(1L)).thenReturn(List.of(postedCardCharge(card, "50.00")));

        assertThrows(IllegalArgumentException.class, () -> service.settle(10L, 11L, null,
                new BigDecimal("50.01"), "STMT-2"));
        verifyNoInteractions(journalService);
        verify(settlements, never()).save(any());
    }

    private GeneralJournal postedCardCharge(ChartOfAccount account, String credit) {
        GeneralJournal journal = new GeneralJournal();
        journal.setStatus(JournalStatus.POSTED);
        JournalEntry entry = new JournalEntry();
        entry.setAccount(account);
        entry.setDebit(BigDecimal.ZERO);
        entry.setCredit(new BigDecimal(credit));
        journal.setEntries(List.of(entry));
        return journal;
    }

    private ChartOfAccount account(Long id, AccountType type) {
        ChartOfAccount account = new ChartOfAccount();
        account.setId(id);
        account.setAccountType(type);
        account.setCategory(type == AccountType.LIABILITY
                ? AccountCategory.CREDIT_CARD : AccountCategory.BANK);
        account.setActive(true);
        account.setCurrency("CAD");
        return account;
    }
}
