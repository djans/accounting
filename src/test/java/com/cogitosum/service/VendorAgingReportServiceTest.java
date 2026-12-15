package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.BillRepository;
import com.cogitosum.repository.BillPaymentRepository;
import com.cogitosum.repository.SupplierCreditAllocationRepository;
import com.cogitosum.repository.SupplierCreditNoteRepository;
import com.cogitosum.repository.SupplierCreditRefundRepository;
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
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VendorAgingReportServiceTest {
    @Mock private BillRepository billRepository;
    @Mock private BillPaymentRepository billPaymentRepository;
    @Mock private SupplierCreditNoteRepository supplierCreditNoteRepository;
    @Mock private SupplierCreditAllocationRepository supplierCreditAllocationRepository;
    @Mock private SupplierCreditRefundRepository supplierCreditRefundRepository;
    @Mock private CurrentCompanyContext companyContext;
    @InjectMocks private VendorAgingReportService service;

    @Test
    void agesPayablesUsingCreditsAndAllocationsDatedAsOfAndExcludesDrafts() {
        when(companyContext.requireCompanyId()).thenReturn(4L);
        Bill source = bill(1L, "Supplier A", BillStatus.PARTIALLY_PAID,
                "100.00", "30.00", "0.00", LocalDate.of(2026, 1, 1));
        Bill target = bill(3L, "Supplier A", BillStatus.PARTIALLY_PAID,
                "80.00", "0.00", "20.00", LocalDate.of(2026, 1, 1));
        Bill draft = bill(2L, "Supplier A", BillStatus.DRAFT,
                "500.00", "0.00", "0.00", LocalDate.of(2025, 1, 1));
        when(billRepository.findAllByCompanyIdOrderByBillNumberDesc(4L)).thenReturn(List.of(source, target, draft));
        BillPayment paymentBefore = payment(source, "30.00", LocalDate.of(2026, 1, 15));
        BillPayment pendingPayment = payment(source, "10.00", LocalDate.of(2026, 1, 20));
        pendingPayment.setStatus(PaymentStatus.PENDING);
        BillPayment paymentAfter = payment(source, "20.00", LocalDate.of(2026, 2, 2));
        when(billPaymentRepository.findByCompanyIdAndBillId(4L, 1L))
                .thenReturn(List.of(paymentBefore, pendingPayment, paymentAfter));
        when(billPaymentRepository.findByCompanyIdAndBillId(4L, 3L)).thenReturn(List.of());
        when(supplierCreditNoteRepository.sumIssuedBySourceBillThroughDate(4L, 1L, LocalDate.of(2026, 2, 1)))
                .thenReturn(new BigDecimal("20.00"));
        when(supplierCreditNoteRepository.sumIssuedBySourceBillThroughDate(4L, 3L, LocalDate.of(2026, 2, 1)))
                .thenReturn(BigDecimal.ZERO);
        when(supplierCreditRefundRepository.sumBySourceBillThroughDate(4L, 1L, LocalDate.of(2026, 2, 1)))
                .thenReturn(BigDecimal.ZERO);
        when(supplierCreditRefundRepository.sumBySourceBillThroughDate(4L, 3L, LocalDate.of(2026, 2, 1)))
                .thenReturn(BigDecimal.ZERO);
        when(supplierCreditAllocationRepository.sumAllocatedFromSourceBillThroughDate(
                4L, 1L, LocalDate.of(2026, 2, 1))).thenReturn(BigDecimal.ZERO);
        when(supplierCreditAllocationRepository.sumAllocatedFromSourceBillThroughDate(
                4L, 3L, LocalDate.of(2026, 2, 1))).thenReturn(BigDecimal.ZERO);
        when(supplierCreditAllocationRepository.sumAllocatedToBillThroughDate(
                4L, 1L, LocalDate.of(2026, 2, 1))).thenReturn(BigDecimal.ZERO);
        when(supplierCreditAllocationRepository.sumAllocatedToBillThroughDate(
                4L, 3L, LocalDate.of(2026, 2, 1))).thenReturn(BigDecimal.ZERO);

        VendorAgingReportService.AgingReport report = service.getAgingReport(LocalDate.of(2026, 2, 1));

        assertEquals(new BigDecimal("120.00"), report.totals().get("days31To60"));
        assertEquals(new BigDecimal("120.00"), report.totals().get("total"));
        assertEquals("Supplier A", report.vendors().get(0).get("vendorName"));
    }

    private Bill bill(Long id, String vendorName, BillStatus status, String total, String paid,
                      String credited, LocalDate dueDate) {
        Vendor vendor = new Vendor();
        vendor.setId(10L);
        vendor.setBusinessName(vendorName);
        Bill bill = new Bill();
        bill.setId(id);
        bill.setVendor(vendor);
        bill.setBillDate(LocalDate.of(2025, 12, 1));
        bill.setDueDate(dueDate);
        bill.setStatus(status);
        bill.setTotalAmount(new BigDecimal(total));
        bill.setPaidAmount(new BigDecimal(paid));
        bill.setCreditedAmount(new BigDecimal(credited));
        return bill;
    }

    private BillPayment payment(Bill bill, String amount, LocalDate date) {
        BillPayment payment = new BillPayment();
        payment.setBill(bill);
        payment.setAmount(new BigDecimal(amount));
        payment.setPaymentDate(date);
        payment.setStatus(PaymentStatus.COMPLETED);
        return payment;
    }
}
