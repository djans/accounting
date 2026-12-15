package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.CardLiabilitySettlementRepository;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Service
public class CardLiabilitySettlementService {
    private final CardLiabilitySettlementRepository settlementRepository;
    private final ChartOfAccountRepository accountRepository;
    private final GeneralJournalRepository journalRepository;
    private final GeneralJournalService journalService;
    private final CurrentCompanyContext companyContext;

    public CardLiabilitySettlementService(CardLiabilitySettlementRepository settlementRepository,
                                          ChartOfAccountRepository accountRepository,
                                          GeneralJournalRepository journalRepository,
                                          GeneralJournalService journalService,
                                          CurrentCompanyContext companyContext) {
        this.settlementRepository = settlementRepository;
        this.accountRepository = accountRepository;
        this.journalRepository = journalRepository;
        this.journalService = journalService;
        this.companyContext = companyContext;
    }

    @Transactional
    public CardLiabilitySettlement settle(Long cardAccountId, Long bankAccountId, LocalDate date,
                                          BigDecimal amount, String statementReference) {
        Long companyId = companyContext.requireCompanyId();
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Settlement amount must be greater than zero");
        }
        String reference = statementReference == null ? "" : statementReference.trim();
        if (reference.isBlank() || reference.length() > 120) {
            throw new IllegalArgumentException("A statement reference of at most 120 characters is required");
        }
        ChartOfAccount card = accountRepository.findLockedByIdAndCompanyId(cardAccountId, companyId)
                .orElseThrow(() -> new IllegalArgumentException("Card liability account not found"));
        ChartOfAccount bank = accountRepository.findLockedByIdAndCompanyId(bankAccountId, companyId)
                .orElseThrow(() -> new IllegalArgumentException("Bank account not found"));
        if (!Boolean.TRUE.equals(card.getActive())
                || card.getAccountType() != AccountType.LIABILITY
                || card.getCategory() != AccountCategory.CREDIT_CARD
                || (card.getCurrency() != null && !"CAD".equalsIgnoreCase(card.getCurrency()))) {
            throw new IllegalArgumentException("The selected card account must be an active CAD credit-card liability");
        }
        if (!Boolean.TRUE.equals(bank.getActive())
                || bank.getAccountType() != AccountType.ASSET
                || bank.getCategory() != AccountCategory.BANK
                || (bank.getCurrency() != null && !"CAD".equalsIgnoreCase(bank.getCurrency()))) {
            throw new IllegalArgumentException("The settlement account must be an active CAD bank account");
        }
        if (settlementRepository.findByCompanyIdAndCardAccountIdAndStatementReference(
                companyId, cardAccountId, reference).isPresent()) {
            throw new IllegalArgumentException("This card statement reference has already been settled");
        }
        BigDecimal outstanding = journalRepository.findAllByCompanyId(companyId).stream()
                .filter(journal -> journal.getStatus() == JournalStatus.POSTED
                        || journal.getStatus() == JournalStatus.REVERSED)
                .flatMap(journal -> journal.getEntries().stream())
                .filter(entry -> entry.getAccount().getId().equals(cardAccountId))
                .map(entry -> entry.getCredit().subtract(entry.getDebit()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (amount.compareTo(outstanding) > 0) {
            throw new IllegalArgumentException("Settlement exceeds the outstanding card liability");
        }

        GeneralJournal journal = new GeneralJournal();
        journal.setJournalDate(date == null ? LocalDate.now() : date);
        journal.setNarrative("Credit card statement settlement");
        journal.setReference("CARD-SETTLEMENT-" + reference);
        journal.getEntries().add(entry(card, amount, BigDecimal.ZERO, "Card liability settlement", 1));
        journal.getEntries().add(entry(bank, BigDecimal.ZERO, amount, "Bank payment for card statement", 2));
        GeneralJournal posted = journalService.postJournal(
                journalService.createJournal(journal).getId(), companyContext.currentUser().getEmail());

        CardLiabilitySettlement settlement = new CardLiabilitySettlement();
        settlement.setCompany(companyContext.requireCompany());
        settlement.setCardAccount(card);
        settlement.setBankAccount(bank);
        settlement.setSettlementDate(journal.getJournalDate());
        settlement.setAmount(amount);
        settlement.setStatementReference(reference);
        settlement.setJournal(posted);
        return settlementRepository.save(settlement);
    }

    private JournalEntry entry(ChartOfAccount account, BigDecimal debit, BigDecimal credit,
                               String description, int line) {
        JournalEntry entry = new JournalEntry();
        entry.setAccount(account);
        entry.setDebit(debit);
        entry.setCredit(credit);
        entry.setDescription(description);
        entry.setLineNumber(line);
        return entry;
    }
}
