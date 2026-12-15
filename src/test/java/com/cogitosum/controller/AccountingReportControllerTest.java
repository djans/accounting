package com.cogitosum.controller;

import com.cogitosum.service.AccountingReportService;
import com.cogitosum.service.CurrentCompanyContext;
import com.cogitosum.entity.Company;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Map;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AccountingReportControllerTest {

    private AccountingReportService reportService;
    private AccountingReportController controller;
    private CurrentCompanyContext companyContext;

    @BeforeEach
    void setUp() {
        reportService = mock(AccountingReportService.class);
        companyContext = mock(CurrentCompanyContext.class);
        controller = new AccountingReportController();
        ReflectionTestUtils.setField(controller, "accountingReportService", reportService);
        ReflectionTestUtils.setField(controller, "companyContext", companyContext);
        Company company = mock(Company.class);
        when(company.getFiscalYearStartMonth()).thenReturn(7);
        when(companyContext.requireCompany()).thenReturn(company);
        when(reportService.getFinancialReports(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any())).thenReturn(Map.of("incomeStatement", Map.of()));
    }

    @Test
    void missingReportDatesDefaultToTheConfiguredFiscalYear() {
        LocalDate today = LocalDate.now();
        LocalDate fiscalStart = LocalDate.of(today.getYear(), 7, 1);
        if (fiscalStart.isAfter(today)) fiscalStart = fiscalStart.minusYears(1);

        ResponseEntity<Map<String, Object>> response = controller.getIncomeStatement(null, null, null);

        assertEquals(200, response.getStatusCode().value());
        verify(reportService).getFinancialReports(
                eq(fiscalStart), eq(today), eq(today));
    }

    @Test
    void rejectsInvertedOrIncompatibleIncomeStatementDates() {
        assertEquals(400, controller.getIncomeStatement(
                LocalDate.of(2026, 12, 31),
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 12, 31)).getStatusCode().value());
        assertEquals(400, controller.getIncomeStatement(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 12, 31),
                LocalDate.of(2026, 11, 30)).getStatusCode().value());
        verifyNoInteractions(reportService);
    }

    @Test
    void forwardsAccountDrilldownDateRangeAndRejectsAnInvertedRange() {
        LocalDate from = LocalDate.of(2026, 7, 1);
        LocalDate to = LocalDate.of(2026, 9, 30);
        when(reportService.getAccountTransactions(12L, from, to)).thenReturn(List.of(Map.of()));

        assertEquals(200, controller.getAccountTransactions(12L, from, to).getStatusCode().value());
        verify(reportService).getAccountTransactions(12L, from, to);
        assertEquals(400, controller.getAccountTransactions(12L, to, from).getStatusCode().value());
    }
}
