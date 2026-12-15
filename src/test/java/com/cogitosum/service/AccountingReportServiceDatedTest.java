package com.cogitosum.service;

import com.cogitosum.entity.AccountType;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.JournalEntry;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.GeneralLedgerRepository;
import com.cogitosum.repository.JournalEntryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountingReportServiceDatedTest {

    @Mock private GeneralLedgerRepository generalLedgerRepository;
    @Mock private ChartOfAccountRepository chartOfAccountRepository;
    @Mock private JournalEntryRepository journalEntryRepository;
    @Mock private CurrentCompanyContext companyContext;
    @InjectMocks private AccountingReportService service;

    @Test
    void reportsSeparateClosingEntriesAndRespectTheSelectedDates() {
        ChartOfAccount cash = account(1L, "1000", "Cash", AccountType.ASSET);
        ChartOfAccount retainedEarnings = account(2L, "3100", "Retained earnings", AccountType.EQUITY);
        ChartOfAccount revenue = account(3L, "4000", "Revenue", AccountType.REVENUE);
        GeneralJournal sale = journal(10L, "J-10", "SALE-1", LocalDate.of(2026, 3, 1));
        GeneralJournal close = journal(11L, "J-11", "FY-CLOSE-1", LocalDate.of(2026, 3, 31));
        close.setStatus(JournalStatus.REVERSED);
        GeneralJournal reopen = journal(12L, "REV-J-11", "Reversal of J-11", LocalDate.of(2026, 4, 2));
        List<JournalEntry> entries = List.of(
                entry(sale, cash, "100.00", "0.00"),
                entry(sale, revenue, "0.00", "100.00"),
                entry(close, revenue, "100.00", "0.00"),
                entry(close, retainedEarnings, "0.00", "100.00"),
                entry(reopen, retainedEarnings, "100.00", "0.00"),
                entry(reopen, revenue, "0.00", "100.00"));
        when(companyContext.requireCompanyId()).thenReturn(77L);
        when(chartOfAccountRepository.findAllByCompanyIdOrderByAccountNumberAsc(77L))
                .thenReturn(List.of(cash, retainedEarnings, revenue));
        when(journalEntryRepository.findReportEntriesThroughDate(eq(77L), anyList(), any(LocalDate.class)))
                .thenReturn(entries);
        when(journalEntryRepository.findReportEntriesBetweenDates(
                eq(77L), anyList(), any(LocalDate.class), any(LocalDate.class))).thenReturn(entries);

        Map<String, Object> reports = service.getFinancialReports(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 4, 30), LocalDate.of(2026, 4, 30));

        Map<String, Object> beforeClose = castMap(reports.get("trialBalanceBeforeClose"));
        Map<String, Object> afterClose = castMap(reports.get("trialBalance"));
        Map<String, Object> income = castMap(reports.get("incomeStatement"));
        Map<String, Object> balanceSheet = castMap(reports.get("balanceSheet"));
        assertEquals(new BigDecimal("100.00"), beforeClose.get("totalDebits"));
        assertEquals(new BigDecimal("300.00"), afterClose.get("totalDebits"));
        assertEquals(new BigDecimal("100.00"), income.get("netIncome"));
        assertEquals(new BigDecimal("100.00"), balanceSheet.get("totalEquityPlusNetIncome"));
        assertEquals(Boolean.TRUE, balanceSheet.get("balanced"));

        assertEquals(new BigDecimal("100.00"), service.getIncomeAccountBalances(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 4, 30)).get(revenue.getId()));
    }

    @Test
    void includesInactiveAccountsInHistoricalIncomeReports() {
        ChartOfAccount archivedRevenue = account(8L, "4099", "Archived revenue", AccountType.REVENUE);
        archivedRevenue.setActive(false);
        GeneralJournal sale = journal(20L, "J-20", "SALE-ARCHIVED", LocalDate.of(2026, 3, 1));
        JournalEntry entry = entry(sale, archivedRevenue, "0.00", "75.00");
        when(companyContext.requireCompanyId()).thenReturn(77L);
        when(journalEntryRepository.findReportEntriesThroughDate(eq(77L), anyList(), any(LocalDate.class)))
                .thenReturn(List.of(entry));
        when(journalEntryRepository.findReportEntriesBetweenDates(
                eq(77L), anyList(), any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of(entry));
        when(chartOfAccountRepository.findAllByCompanyIdOrderByAccountNumberAsc(77L))
                .thenReturn(List.of(archivedRevenue));

        Map<Long, BigDecimal> balances = service.getIncomeAccountBalances(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));

        assertEquals(new BigDecimal("75.00"), balances.get(8L));
    }

    @Test
    void rejectsIncomeStatementEndDateAfterTheBalanceSheetAsOfDate() {
        assertThrows(IllegalArgumentException.class, () -> service.getFinancialReports(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 12, 31),
                LocalDate.of(2026, 11, 30)));
    }

    @Test
    void datedFinancialStatementExportsUseExactlyTwoDecimalPlaces() {
        Map<String, Object> accountRow = Map.of(
                "accountNumber", "1000",
                "accountName", "Cash",
                "accountType", "ASSET",
                "debitBalance", new BigDecimal("1"),
                "creditBalance", BigDecimal.ZERO,
                "balance", new BigDecimal("1"));
        Map<String, Object> trialBalance = Map.of(
                "accounts", Map.of("1000", accountRow),
                "totalDebits", new BigDecimal("1"),
                "totalCredits", BigDecimal.ZERO,
                "categoryTotals", Map.of(
                        AccountType.ASSET, new BigDecimal("1"),
                        AccountType.LIABILITY, BigDecimal.ZERO,
                        AccountType.EQUITY, BigDecimal.ZERO));
        Map<String, Object> reports = Map.of(
                "trialBalanceBeforeClose", trialBalance,
                "trialBalance", trialBalance,
                "balanceSheet", Map.of(
                        "assets", List.of(accountRow),
                        "liabilities", List.of(),
                        "equity", List.of(),
                        "totalAssets", new BigDecimal("1"),
                        "totalLiabilities", BigDecimal.ZERO,
                        "totalEquity", BigDecimal.ZERO,
                        "netIncome", BigDecimal.ZERO,
                        "totalLiabilitiesAndEquity", new BigDecimal("1")),
                "incomeStatement", Map.of(
                        "revenue", List.of(),
                        "expenses", List.of(),
                        "totalRevenue", BigDecimal.ZERO,
                        "totalExpenses", BigDecimal.ZERO,
                        "netIncome", BigDecimal.ZERO));

        String csv = service.generateTrialBalanceCsv(trialBalance);
        String text = service.generateFinancialStatementsTxt(
                reports, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), LocalDate.of(2026, 12, 31));

        assertTrue(csv.contains("\"1000\",\"Cash\",\"ASSET\",1.00,0.00,1.00"), csv);
        assertTrue(text.contains("Dr 1.00 | Cr 0.00"));
        assertTrue(text.contains("Total ASSETS: 1.00"));
        assertTrue(text.contains("Total liabilities and equity: 1.00"));
    }

    @Test
    void accountActivityExcludesDraftsButKeepsPostedAndReversedEntries() {
        GeneralJournal draft = journal(30L, "DRAFT-30", null, LocalDate.of(2026, 3, 1));
        draft.setStatus(JournalStatus.DRAFT);
        GeneralJournal posted = journal(31L, "POSTED-31", null, LocalDate.of(2026, 3, 2));
        GeneralJournal reversed = journal(32L, "REVERSED-32", null, LocalDate.of(2026, 3, 3));
        reversed.setStatus(JournalStatus.REVERSED);
        ChartOfAccount cash = account(1L, "1000", "Cash", AccountType.ASSET);
        List<JournalEntry> entries = List.of(
                entry(draft, cash, "20.00", "0.00"),
                entry(posted, cash, "30.00", "0.00"),
                entry(reversed, cash, "40.00", "0.00"));
        when(companyContext.requireCompanyId()).thenReturn(77L);
        when(journalEntryRepository.findByJournalCompanyIdAndAccountId(77L, 1L)).thenReturn(entries);

        List<Map<String, Object>> activity = service.getAccountTransactions(1L);

        assertEquals(2, activity.size());
        assertEquals(List.of(JournalStatus.REVERSED, JournalStatus.POSTED),
                activity.stream().map(row -> (JournalStatus) row.get("status")).toList());
    }

    @Test
    void balancedOpeningJournalIsIncludedInDatedStatements() {
        LocalDate openingDate = LocalDate.of(2026, 1, 1);
        ChartOfAccount cash = account(40L, "1000", "Opening cash", AccountType.ASSET);
        ChartOfAccount equity = account(41L, "3000", "Opening equity", AccountType.EQUITY);
        cash.setOpeningBalance(new BigDecimal("1000.00"));
        cash.setOpeningBalanceDate(openingDate);
        GeneralJournal opening = journal(42L, "OPEN-42", "OPENING-2026", openingDate);
        List<JournalEntry> entries = List.of(entry(opening, equity, "0.00", "1000.00"));
        when(companyContext.requireCompanyId()).thenReturn(77L);
        when(chartOfAccountRepository.findAllByCompanyIdOrderByAccountNumberAsc(77L))
                .thenReturn(List.of(cash, equity));
        when(journalEntryRepository.findReportEntriesThroughDate(
                eq(77L), anyList(), eq(openingDate))).thenReturn(entries);
        when(journalEntryRepository.findReportEntriesBetweenDates(
                eq(77L), anyList(), eq(openingDate), eq(openingDate))).thenReturn(entries);

        Map<String, Object> reports = service.getFinancialReports(openingDate, openingDate, openingDate);

        Map<String, Object> trialBalance = castMap(reports.get("trialBalance"));
        Map<String, Object> balanceSheet = castMap(reports.get("balanceSheet"));
        assertEquals(new BigDecimal("1000.00"), trialBalance.get("totalDebits"));
        assertEquals(new BigDecimal("1000.00"), trialBalance.get("totalCredits"));
        assertEquals(Boolean.TRUE, balanceSheet.get("balanced"));
        assertEquals(new BigDecimal("1000.00"), balanceSheet.get("totalAssets"));
    }

    @Test
    void appliesOpeningBalancesWithoutOpeningJournalsOnlyOnOrAfterTheirDates() {
        LocalDate openingDate = LocalDate.of(2026, 1, 1);
        ChartOfAccount cash = account(50L, "1000", "Opening cash", AccountType.ASSET);
        cash.setOpeningBalance(new BigDecimal("1000.00"));
        cash.setOpeningBalanceDate(openingDate);
        ChartOfAccount equity = account(51L, "3000", "Opening equity", AccountType.EQUITY);
        equity.setOpeningBalance(new BigDecimal("1000.00"));
        equity.setOpeningBalanceDate(openingDate);
        when(companyContext.requireCompanyId()).thenReturn(77L);
        when(chartOfAccountRepository.findAllByCompanyIdOrderByAccountNumberAsc(77L))
                .thenReturn(List.of(cash, equity));
        when(journalEntryRepository.findReportEntriesThroughDate(eq(77L), anyList(), any(LocalDate.class)))
                .thenReturn(List.of());
        when(journalEntryRepository.findReportEntriesBetweenDates(
                eq(77L), anyList(), any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of());

        Map<String, Object> beforeOpening = service.getFinancialReports(
                LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31), LocalDate.of(2025, 12, 31));
        Map<String, Object> asOfOpening = service.getFinancialReports(
                openingDate, openingDate, openingDate);

        Map<String, Object> beforeTrialBalance = castMap(beforeOpening.get("trialBalance"));
        Map<String, Object> afterTrialBalance = castMap(asOfOpening.get("trialBalance"));
        Map<String, Object> afterBalanceSheet = castMap(asOfOpening.get("balanceSheet"));
        assertEquals(BigDecimal.ZERO, beforeTrialBalance.get("totalDebits"));
        assertEquals(BigDecimal.ZERO, beforeTrialBalance.get("totalCredits"));
        assertEquals(new BigDecimal("1000.00"), afterTrialBalance.get("totalDebits"));
        assertEquals(new BigDecimal("1000.00"), afterTrialBalance.get("totalCredits"));
        assertEquals(new BigDecimal("1000.00"), afterBalanceSheet.get("totalAssets"));
        assertEquals(Boolean.TRUE, afterBalanceSheet.get("balanced"));
    }

    private ChartOfAccount account(Long id, String number, String name, AccountType type) {
        ChartOfAccount account = new ChartOfAccount();
        account.setId(id);
        account.setAccountNumber(number);
        account.setAccountName(name);
        account.setAccountType(type);
        return account;
    }

    private GeneralJournal journal(Long id, String number, String reference, LocalDate date) {
        GeneralJournal journal = new GeneralJournal();
        journal.setId(id);
        journal.setJournalNumber(number);
        journal.setReference(reference);
        journal.setJournalDate(date);
        journal.setStatus(JournalStatus.POSTED);
        return journal;
    }

    private JournalEntry entry(GeneralJournal journal, ChartOfAccount account, String debit, String credit) {
        JournalEntry entry = new JournalEntry();
        entry.setJournal(journal);
        entry.setAccount(account);
        entry.setDebit(new BigDecimal(debit));
        entry.setCredit(new BigDecimal(credit));
        return entry;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Object value) {
        return (Map<String, Object>) value;
    }
}
