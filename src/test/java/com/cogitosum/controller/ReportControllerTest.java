package com.cogitosum.controller;

import com.cogitosum.service.BillingReportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class ReportControllerTest {
    private BillingReportService billingReportService;
    private ReportController controller;

    @BeforeEach
    void setUp() {
        billingReportService = mock(BillingReportService.class);
        controller = new ReportController();
        ReflectionTestUtils.setField(controller, "billingReportService", billingReportService);
    }

    @Test
    void rejectsReversedRevenueAndTaxRangesAsBadRequests() {
        LocalDate start = LocalDate.of(2026, 2, 1);
        LocalDate end = LocalDate.of(2026, 1, 1);

        assertEquals(400, controller.getRevenueReport(start, end).getStatusCode().value());
        assertEquals(400, controller.getTaxSummary(start, end).getStatusCode().value());
        verifyNoInteractions(billingReportService);
    }

    @Test
    void forwardsSelectedDateToReceivablesAging() {
        LocalDate asOf = LocalDate.of(2026, 8, 31);

        assertEquals(200, controller.getAgingAnalysis(asOf).getStatusCode().value());

        verify(billingReportService).getAgingAnalysis(asOf);
    }
}
