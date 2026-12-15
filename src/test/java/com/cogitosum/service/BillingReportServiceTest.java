package com.cogitosum.service;

import com.cogitosum.entity.CreditNote;
import com.cogitosum.entity.CreditNoteStatus;
import com.cogitosum.entity.Invoice;
import com.cogitosum.entity.InvoiceStatus;
import com.cogitosum.entity.Payment;
import com.cogitosum.entity.PaymentStatus;
import com.cogitosum.repository.CreditNoteAllocationRepository;
import com.cogitosum.repository.CreditNoteRefundRepository;
import com.cogitosum.repository.CreditNoteRepository;
import com.cogitosum.repository.InvoiceRepository;
import com.cogitosum.repository.PaymentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BillingReportServiceTest {
    @Mock private InvoiceRepository invoiceRepository;
    @Mock private CurrentCompanyContext companyContext;
    @Mock private CreditNoteRepository creditNoteRepository;
    @Mock private CreditNoteRefundRepository creditNoteRefundRepository;
    @Mock private CreditNoteAllocationRepository creditNoteAllocationRepository;
    @Mock private PaymentRepository paymentRepository;
    @InjectMocks private BillingReportService service;

    @Test
    void revenueReportExcludesDraftsAndCancelledInvoicesAndUsesDatedPayments() {
        LocalDate start = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 1, 31);
        when(companyContext.requireCompanyId()).thenReturn(77L);

        Invoice issued = invoice(1L, "100.00", InvoiceStatus.VIEWED, end);
        issued.setOpeningPaidAmount(new BigDecimal("10.00"));
        Invoice draft = invoice(2L, "400.00", InvoiceStatus.DRAFT, end);
        Invoice cancelled = invoice(3L, "200.00", InvoiceStatus.CANCELLED, end);
        cancelled.setCancelledAt(LocalDateTime.of(2026, 1, 20, 12, 0));
        Invoice cancelledLater = invoice(4L, "25.00", InvoiceStatus.CANCELLED, end);
        cancelledLater.setCancelledAt(LocalDateTime.of(2026, 2, 1, 12, 0));
        when(invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(77L, start, end))
                .thenReturn(List.of(issued, draft, cancelled, cancelledLater));
        when(paymentRepository.findByCompanyIdAndInvoiceId(77L, 1L)).thenReturn(List.of(
                payment(issued, "20.00", LocalDate.of(2026, 1, 15)),
                payment(issued, "30.00", LocalDate.of(2026, 2, 1))));
        when(paymentRepository.findByCompanyIdAndInvoiceId(77L, 4L)).thenReturn(List.of());
        when(creditNoteRepository.findByCompanyIdAndStatusAndCreditNoteDateBetweenOrderByCreditNoteDateDescIdDesc(
                77L, CreditNoteStatus.ISSUED, start, end)).thenReturn(List.of());

        Map<String, BigDecimal> report = service.getRevenueReport(start, end);

        assertEquals(new BigDecimal("125.00"), report.get("totalRevenue"));
        assertEquals(new BigDecimal("30.00"), report.get("totalPaid"));
        assertEquals(new BigDecimal("95.00"), report.get("totalOutstanding"));
        assertEquals(new BigDecimal("2"), report.get("invoiceCount"));
    }

    @Test
    void taxSummaryIncludesOtherConfiguredTaxAndSubtractsIssuedCredits() {
        LocalDate start = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 1, 31);
        when(companyContext.requireCompanyId()).thenReturn(77L);
        Invoice issued = invoice(1L, "100.00", InvoiceStatus.SENT, end);
        issued.setGstAmount(new BigDecimal("5.00"));
        issued.setHstAmount(new BigDecimal("3.00"));
        issued.setQstAmount(new BigDecimal("2.00"));
        issued.setOtherTaxAmount(new BigDecimal("4.00"));
        Invoice draft = invoice(2L, "200.00", InvoiceStatus.DRAFT, end);
        draft.setOtherTaxAmount(new BigDecimal("20.00"));
        when(invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(77L, start, end))
                .thenReturn(List.of(issued, draft));

        CreditNote credit = new CreditNote();
        credit.setGstAmount(new BigDecimal("1.00"));
        credit.setHstAmount(BigDecimal.ZERO);
        credit.setQstAmount(BigDecimal.ZERO);
        credit.setOtherTaxAmount(new BigDecimal("1.00"));
        when(creditNoteRepository.findByCompanyIdAndStatusAndCreditNoteDateBetweenOrderByCreditNoteDateDescIdDesc(
                77L, CreditNoteStatus.ISSUED, start, end)).thenReturn(List.of(credit));

        Map<String, BigDecimal> report = service.getTaxSummary(start, end);

        assertEquals(new BigDecimal("4.00"), report.get("totalGst"));
        assertEquals(new BigDecimal("3.00"), report.get("totalHst"));
        assertEquals(new BigDecimal("2.00"), report.get("totalQst"));
        assertEquals(new BigDecimal("3.00"), report.get("totalOther"));
        assertEquals(new BigDecimal("12.00"), report.get("totalTax"));
    }

    @Test
    void rejectsReversedBillingReportDates() {
        assertThrows(IllegalArgumentException.class, () -> service.getRevenueReport(
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 1, 1)));
        assertThrows(IllegalArgumentException.class, () -> service.getTaxSummary(
                LocalDate.of(2026, 2, 1), LocalDate.of(2026, 1, 1)));
    }

    private Invoice invoice(Long id, String total, InvoiceStatus status, LocalDate date) {
        Invoice invoice = new Invoice();
        invoice.setId(id);
        invoice.setInvoiceDate(date);
        invoice.setDueDate(date);
        invoice.setTotalAmount(new BigDecimal(total));
        invoice.setPaidAmount(BigDecimal.ZERO);
        invoice.setOpeningPaidAmount(BigDecimal.ZERO);
        invoice.setStatus(status);
        return invoice;
    }

    private Payment payment(Invoice invoice, String amount, LocalDate date) {
        Payment payment = new Payment();
        payment.setInvoice(invoice);
        payment.setAmount(new BigDecimal(amount));
        payment.setPaymentDate(date);
        payment.setStatus(PaymentStatus.COMPLETED);
        return payment;
    }
}
