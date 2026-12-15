package com.cogitosum.service;

import com.cogitosum.entity.AccountCategory;
import com.cogitosum.entity.AccountType;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.FiscalYear;
import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.entity.TaxAgency;
import com.cogitosum.entity.TaxFilingPeriod;
import com.cogitosum.entity.TaxFilingSettlement;
import com.cogitosum.entity.TaxFilingStatus;
import com.cogitosum.repository.GeneralJournalRepository;
import com.cogitosum.repository.TaxFilingPeriodRepository;
import com.cogitosum.repository.TaxFilingSettlementRepository;
import com.cogitosum.repository.TaxReturnRowSnapshotRepository;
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
class TaxFilingConcurrencyIntegrationTest {

    @Autowired private CurrentCompanyContext companyContext;
    @Autowired private FiscalYearService fiscalYearService;
    @Autowired private ChartOfAccountService accountService;
    @Autowired private TaxAgencyService agencyService;
    @Autowired private TaxFilingService filingService;
    @Autowired private TaxFilingPeriodRepository periodRepository;
    @Autowired private TaxFilingSettlementRepository settlementRepository;
    @Autowired private TaxReturnRowSnapshotRepository snapshotRepository;
    @Autowired private GeneralJournalRepository journalRepository;

    @Test
    void concurrentFullSettlementsPostOnlyOnePaymentAndOneJournal() throws Exception {
        String unique = UUID.randomUUID().toString().replace("-", "");
        int year = 2100 + Math.floorMod(unique.hashCode(), 800);
        LocalDate yearStart = LocalDate.of(year, 1, 1);
        LocalDate yearEnd = LocalDate.of(year, 12, 31);
        LocalDate periodStart = yearStart.plusMonths(1);
        LocalDate periodEnd = periodStart.plusMonths(2).minusDays(1);
        fiscalYearService.createFiscalYear(fiscalYear("Tax settlement " + unique, yearStart, yearEnd));

        TaxAgency agency = agencyService.getByCode(TaxFilingService.CRA_CODE)
                .orElseGet(() -> {
                    TaxAgency created = new TaxAgency();
                    created.setCode(TaxFilingService.CRA_CODE);
                    created.setName("Canada Revenue Agency");
                    return agencyService.createAgency(created);
                });
        ChartOfAccount payable = accountService.getAccountByNumber("2310")
                .orElseGet(() -> account("2310", "TPS Payable", AccountType.LIABILITY,
                        AccountCategory.OTHER_CURRENT_LIABILITY));
        assertEquals(AccountType.LIABILITY, payable.getAccountType());
        assertTrue(Boolean.TRUE.equals(payable.getActive()));

        ChartOfAccount bank = account("TAX-BANK-" + unique.substring(0, 8),
                "Concurrent tax settlement bank " + unique.substring(0, 8),
                AccountType.ASSET, AccountCategory.BANK);
        TaxFilingPeriod period = filingService.createPeriod(agency.getId(), periodStart, periodEnd);
        period.setStatus(TaxFilingStatus.FILED);
        period.setTaxCollected(new BigDecimal("20.00"));
        period.setTaxItc(BigDecimal.ZERO);
        period.setNetOwing(new BigDecimal("20.00"));
        period = periodRepository.save(period);

        Long periodId = period.getId();
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        assertOnlyOneSucceeds(
                () -> filingService.recordSettlement(
                        periodId, bank.getAccountNumber(), periodEnd, new BigDecimal("20.00"), "poster-one"),
                () -> filingService.recordSettlement(
                        periodId, bank.getAccountNumber(), periodEnd, new BigDecimal("20.00"), "poster-two"),
                authentication,
                TaxFilingStatus.PAID);

        TaxFilingPeriod settled = periodRepository.findByIdAndCompanyId(
                periodId, companyContext.requireCompanyId()).orElseThrow();
        assertEquals(TaxFilingStatus.PAID, settled.getStatus());
        List<TaxFilingSettlement> settlements = settlementRepository
                .findByCompanyIdAndPeriodIdOrderBySettlementDateAscIdAsc(
                        companyContext.requireCompanyId(), periodId);
        assertEquals(1, settlements.size());
        GeneralJournal journal = journalRepository.findByIdAndCompanyId(
                settlements.getFirst().getJournal().getId(), companyContext.requireCompanyId()).orElseThrow();
        assertEquals(JournalStatus.POSTED, journal.getStatus());
        assertEquals(2, journal.getEntries().size());
        assertEquals("2310", journal.getEntries().getFirst().getAccount().getAccountNumber());
        assertEquals(new BigDecimal("20.00"), journal.getEntries().getFirst().getDebit());
        assertEquals(bank.getAccountNumber(), journal.getEntries().getLast().getAccount().getAccountNumber());
        assertEquals(new BigDecimal("20.00"), journal.getEntries().getLast().getCredit());
        assertEquals(new BigDecimal("20.00"), journal.getEntries().stream()
                .map(entry -> entry.getDebit().subtract(entry.getCredit()))
                .filter(balance -> balance.signum() > 0)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        assertEquals(new BigDecimal("-20.00"), journal.getEntries().stream()
                .map(entry -> entry.getDebit().subtract(entry.getCredit()))
                .filter(balance -> balance.signum() < 0)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    @Test
    void concurrentFilingAndCancellationLeaveOneConsistentTerminalState() throws Exception {
        String unique = UUID.randomUUID().toString().replace("-", "");
        int year = 2100 + Math.floorMod(unique.hashCode(), 800);
        LocalDate yearStart = LocalDate.of(year, 1, 1);
        LocalDate yearEnd = LocalDate.of(year, 12, 31);
        LocalDate periodStart = yearStart.plusMonths(4);
        LocalDate periodEnd = periodStart.plusMonths(2).minusDays(1);
        fiscalYearService.createFiscalYear(fiscalYear("Tax filing race " + unique, yearStart, yearEnd));
        TaxAgency agency = agencyService.getByCode(TaxFilingService.CRA_CODE)
                .orElseThrow(() -> new IllegalStateException("The seeded CRA agency is required"));
        TaxFilingPeriod period = filingService.createPeriod(agency.getId(), periodStart, periodEnd);
        Long periodId = period.getId();
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        assertOnlyOneSucceeds(
                () -> filingService.file(periodId, "filer-one"),
                () -> {
                    filingService.cancel(periodId);
                    return period;
                },
                authentication,
                null);

        TaxFilingPeriod finalPeriod = periodRepository.findByIdAndCompanyId(
                periodId, companyContext.requireCompanyId()).orElseThrow();
        assertTrue(finalPeriod.getStatus() == TaxFilingStatus.CANCELLED
                || finalPeriod.getStatus() == TaxFilingStatus.SETTLED);
        if (finalPeriod.getStatus() == TaxFilingStatus.CANCELLED) {
            assertTrue(snapshotRepository.findByPeriodIdOrderByDisplayOrderAsc(periodId).isEmpty());
        } else {
            assertTrue(!snapshotRepository.findByPeriodIdOrderByDisplayOrderAsc(periodId).isEmpty());
        }
    }

    private void assertOnlyOneSucceeds(
            Callable<TaxFilingPeriod> first, Callable<TaxFilingPeriod> second,
            Authentication authentication, TaxFilingStatus expectedStatus) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<TaxFilingPeriod> firstResult = executor.submit(
                    () -> runTogether(first, authentication, ready, start));
            Future<TaxFilingPeriod> secondResult = executor.submit(
                    () -> runTogether(second, authentication, ready, start));
            assertTrue(ready.await(30, TimeUnit.SECONDS), "Both settlement workers should reach the start barrier");
            start.countDown();

            int successes = 0;
            int rejections = 0;
            for (Future<TaxFilingPeriod> result : List.of(firstResult, secondResult)) {
                try {
                    TaxFilingPeriod completed = result.get(30, TimeUnit.SECONDS);
                    if (expectedStatus != null) {
                        assertEquals(expectedStatus, completed.getStatus());
                    }
                    successes++;
                } catch (ExecutionException exception) {
                    assertTrue(exception.getCause() instanceof IllegalStateException);
                    rejections++;
                }
            }
            assertEquals(1, successes);
            assertEquals(1, rejections);
        } finally {
            executor.shutdownNow();
        }
    }

    private TaxFilingPeriod runTogether(
            Callable<TaxFilingPeriod> operation, Authentication authentication,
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

    private ChartOfAccount account(String number, String name, AccountType type, AccountCategory category) {
        ChartOfAccount account = new ChartOfAccount();
        account.setAccountNumber(number);
        account.setAccountName(name);
        account.setAccountType(type);
        account.setCategory(category);
        account.setDescription("Concurrent tax settlement fixture");
        return accountService.createAccount(account);
    }
}
