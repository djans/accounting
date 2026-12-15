package com.cogitosum.service;

import com.cogitosum.entity.AccountType;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.FiscalYear;
import com.cogitosum.entity.FiscalYearAuditEventType;
import com.cogitosum.entity.FiscalYearStatus;
import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.JournalEntry;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.repository.FiscalYearRepository;
import com.cogitosum.repository.FiscalYearAuditEventRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql=")
@Transactional
@WithMockUser(username = "test-admin@example.test", roles = "ADMIN")
class FiscalYearClosePostingIntegrationTest {

    @Autowired private CurrentCompanyContext companyContext;
    @Autowired private FiscalYearService fiscalYearService;
    @Autowired private FiscalYearCloseService fiscalYearCloseService;
    @Autowired private GeneralJournalService journalService;
    @Autowired private GeneralJournalRepository journalRepository;
    @Autowired private FiscalYearRepository fiscalYearRepository;
    @Autowired private FiscalYearAuditEventRepository auditEventRepository;
    @Autowired private ChartOfAccountService accountService;

    @Test
    void closesAndReopensFiscalYearWithPostedClosingAndReversalEntries() {
        LocalDate start = LocalDate.of(2097, 1, 1);
        LocalDate end = LocalDate.of(2097, 12, 31);
        Long companyId = companyContext.requireCompanyId();
        ChartOfAccount cash = account("FY-TEST-CASH", "Test cash", AccountType.ASSET);
        ChartOfAccount revenue = account("FY-TEST-REV", "Test revenue", AccountType.REVENUE);
        ChartOfAccount expense = account("FY-TEST-EXP", "Test expense", AccountType.EXPENSE);
        account("3100", "Retained earnings", AccountType.EQUITY);

        FiscalYear fiscalYear = new FiscalYear();
        fiscalYear.setLabel("Test FY 2097");
        fiscalYear.setStartDate(start);
        fiscalYear.setEndDate(end);
        fiscalYear = fiscalYearService.createFiscalYear(fiscalYear);

        GeneralJournal activity = new GeneralJournal();
        activity.setJournalDate(end);
        activity.setNarrative("Fiscal-year close integration fixture");
        activity.getEntries().add(entry(cash, "300.00", "0.00", 1));
        activity.getEntries().add(entry(expense, "200.00", "0.00", 2));
        activity.getEntries().add(entry(revenue, "0.00", "500.00", 3));
        GeneralJournal postedActivity = journalService.createJournal(activity);
        journalService.postJournal(postedActivity.getId(), "fixture-user");

        FiscalYear closed = fiscalYearCloseService.close(fiscalYear.getId());
        assertEquals(FiscalYearStatus.CLOSED, closed.getStatus());
        assertEquals("test-admin@example.test", closed.getClosedBy());
        Long closingJournalId = closed.getClosingJournal().getId();
        assertEquals(JournalStatus.POSTED, closed.getClosingJournal().getStatus());

        FiscalYear reopened = fiscalYearCloseService.reopen(fiscalYear.getId());
        assertEquals(FiscalYearStatus.OPEN, reopened.getStatus());
        assertNull(reopened.getClosingJournal());
        GeneralJournal persistedClosingJournal = journalRepository
                .findByIdAndCompanyId(closingJournalId, companyId).orElseThrow();
        assertEquals(JournalStatus.REVERSED, persistedClosingJournal.getStatus());
        GeneralJournal reversal = journalRepository.findByCompanyIdAndReference(
                companyId, "Reversal of " + persistedClosingJournal.getJournalNumber()).orElseThrow();
        assertEquals(end, reversal.getJournalDate());
        assertEquals(JournalStatus.POSTED, reversal.getStatus());
        assertEquals("test-admin@example.test", reversal.getPostedBy());
        var history = auditEventRepository
                .findByFiscalYearIdAndCompanyIdOrderByOccurredAtDescIdDesc(fiscalYear.getId(), companyId);
        assertEquals(2, history.size());
        assertEquals(FiscalYearAuditEventType.REOPENED, history.get(0).getEventType());
        assertEquals("test-admin@example.test", history.get(0).getActor());
        assertEquals(FiscalYearAuditEventType.CLOSED, history.get(1).getEventType());
        assertEquals(end, fiscalYearRepository.findByIdAndCompanyId(fiscalYear.getId(), companyId)
                .orElseThrow().getEndDate());
    }

    private ChartOfAccount account(String number, String name, AccountType type) {
        ChartOfAccount account = new ChartOfAccount();
        account.setAccountNumber(number);
        account.setAccountName(name);
        account.setAccountType(type);
        account.setDescription("Fiscal-year integration fixture");
        return accountService.createAccount(account);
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
