package com.cogitosum.web;

import com.cogitosum.entity.Company;
import com.cogitosum.service.AccountingReportService;
import com.cogitosum.service.BillingReportService;
import com.cogitosum.service.CurrentCompanyContext;
import com.cogitosum.service.FinancialStatementsPdfService;
import com.cogitosum.service.VendorAgingReportService;
import com.cogitosum.entity.Company;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.ui.ExtendedModelMap;

import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ReportWebControllerTest {

    private AccountingReportService accountingReportService;
    private FinancialStatementsPdfService pdfService;
    private BillingReportService billingReportService;
    private VendorAgingReportService vendorAgingReportService;
    private CurrentCompanyContext companyContext;
    private ReportWebController controller;
    private Map<String, Object> reports;

    @BeforeEach
    void setUp() {
        accountingReportService = mock(AccountingReportService.class);
        pdfService = mock(FinancialStatementsPdfService.class);
        billingReportService = mock(BillingReportService.class);
        vendorAgingReportService = mock(VendorAgingReportService.class);
        companyContext = mock(CurrentCompanyContext.class);
        controller = new ReportWebController();
        ReflectionTestUtils.setField(controller, "billingReportService", billingReportService);
        ReflectionTestUtils.setField(controller, "accountingReportService", accountingReportService);
        ReflectionTestUtils.setField(controller, "financialStatementsPdfService", pdfService);
        ReflectionTestUtils.setField(controller, "companyContext", companyContext);
        ReflectionTestUtils.setField(controller, "vendorAgingReportService", vendorAgingReportService);
        reports = Map.of(
                "trialBalance", Map.of(),
                "trialBalanceBeforeClose", Map.of(),
                "balanceSheet", Map.of(),
                "incomeStatement", Map.of());
        when(accountingReportService.getFinancialReports(any(), any(), any())).thenReturn(reports);
        when(accountingReportService.generateTrialBalanceCsv(anyMap())).thenReturn("trial-balance");
        when(pdfService.generate(anyMap(), anyString(), anyString(), any(), any(), any(), any()))
                .thenReturn(new byte[]{1});
        Company company = mock(Company.class);
        when(company.getName()).thenReturn("Example Co.");
        when(company.getCurrency()).thenReturn("CAD");
        when(company.getFiscalYearStartMonth()).thenReturn(7);
        when(companyContext.requireCompany()).thenReturn(company);
    }

    @Test
    void htmlPdfAndCsvUseTheSameResolvedReportDates() {
        LocalDate asOf = LocalDate.of(2026, 8, 31);
        LocalDate start = LocalDate.of(2026, 4, 1);
        LocalDate end = LocalDate.of(2026, 8, 31);

        assertEquals("reports/accounting",
                controller.accounting(asOf, start, end, new ExtendedModelMap()));
        assertEquals(200, controller.downloadAccountingPdf(asOf, start, end).getStatusCode().value());
        assertEquals(200, controller.downloadTrialBalanceCsv(asOf, start, end).getStatusCode().value());

        verify(accountingReportService, org.mockito.Mockito.times(3))
                .getFinancialReports(start, end, asOf);
        verify(pdfService).generate(eq(reports), eq("Example Co."), eq("CAD"), eq(start), eq(end), eq(asOf),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void omittedDatesDefaultToConfiguredFiscalYearAndInvalidDatesAreRejectedBeforeReporting() {
        LocalDate today = LocalDate.now();
        LocalDate fiscalStart = LocalDate.of(today.getYear(), 7, 1);
        if (fiscalStart.isAfter(today)) fiscalStart = fiscalStart.minusYears(1);

        controller.accounting(null, null, null, new ExtendedModelMap());

        verify(accountingReportService).getFinancialReports(
                fiscalStart, today, today);
        verifyNoInteractions(pdfService);

        assertThrows(IllegalArgumentException.class,
                () -> controller.downloadAccountingPdf(
                        LocalDate.of(2026, 1, 1),
                        LocalDate.of(2026, 8, 1),
                        LocalDate.of(2026, 8, 31)));
        assertThrows(IllegalArgumentException.class,
                () -> controller.downloadTrialBalanceCsv(
                        LocalDate.of(2026, 8, 1),
                        LocalDate.of(2026, 9, 1),
                        LocalDate.of(2026, 8, 31)));
        verify(accountingReportService, org.mockito.Mockito.times(1))
                .getFinancialReports(any(), any(), any());
    }

    @Test
    void billingReportDefaultsToTheConfiguredFiscalYear() {
        LocalDate today = LocalDate.now();
        LocalDate fiscalStart = LocalDate.of(today.getYear(), 7, 1);
        if (fiscalStart.isAfter(today)) fiscalStart = fiscalStart.minusYears(1);
        when(billingReportService.getRevenueReport(fiscalStart, today)).thenReturn(Map.of());
        when(billingReportService.getInvoiceStatusSummary()).thenReturn(Map.of());
        when(billingReportService.getTaxSummary(fiscalStart, today)).thenReturn(Map.of());

        assertEquals("reports/billing",
                controller.billing(null, null, new ExtendedModelMap()));

        verify(billingReportService).getRevenueReport(fiscalStart, today);
        verify(billingReportService).getTaxSummary(fiscalStart, today);
    }

    @Test
    void vendorAgingScreenUsesSelectedAsOfDateAndModelData() {
        LocalDate asOf = LocalDate.of(2026, 9, 30);
        VendorAgingReportService.AgingReport report =
                new VendorAgingReportService.AgingReport(asOf, Map.of("total", 0), java.util.List.of());
        when(vendorAgingReportService.getAgingReport(asOf)).thenReturn(report);
        ExtendedModelMap model = new ExtendedModelMap();

        assertEquals("reports/vendor-aging", controller.vendorAging(asOf, model));

        assertEquals(asOf, model.get("asOf"));
        assertEquals("vendor-aging", model.get("active"));
    }
}
