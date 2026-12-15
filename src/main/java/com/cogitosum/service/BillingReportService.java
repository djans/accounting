package com.cogitosum.service;

import com.cogitosum.entity.Invoice;
import com.cogitosum.entity.InvoiceStatus;
import com.cogitosum.repository.InvoiceRepository;
import com.cogitosum.repository.CreditNoteRepository;
import com.cogitosum.repository.CreditNoteRefundRepository;
import com.cogitosum.repository.CreditNoteAllocationRepository;
import com.cogitosum.repository.PaymentRepository;
import com.cogitosum.entity.CreditNote;
import com.cogitosum.entity.CreditNoteStatus;
import com.cogitosum.entity.Payment;
import com.cogitosum.entity.PaymentStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.LinkedHashMap;

@Service
public class BillingReportService {

    @Autowired
    private InvoiceRepository invoiceRepository;

    @Autowired
    private CurrentCompanyContext companyContext;

    @Autowired
    private CreditNoteRepository creditNoteRepository;

    @Autowired
    private CreditNoteRefundRepository creditNoteRefundRepository;

    @Autowired
    private CreditNoteAllocationRepository creditNoteAllocationRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    public Map<String, BigDecimal> getRevenueReport(LocalDate startDate, LocalDate endDate) {
        requireValidDateRange(startDate, endDate);
        Long companyId = companyContext.requireCompanyId();
        List<Invoice> invoices = invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                companyId, startDate, endDate);

        BigDecimal totalRevenue = BigDecimal.ZERO;
        BigDecimal totalPaid = BigDecimal.ZERO;
        BigDecimal totalOutstanding = BigDecimal.ZERO;
        long invoiceCount = 0;

        for (Invoice invoice : invoices) {
            if (isIssuedAsOf(invoice, endDate)) {
                invoiceCount++;
                BigDecimal paidAsOf = paidAmountAsOf(invoice, endDate);
                totalRevenue = totalRevenue.add(invoice.getTotalAmount());
                totalPaid = totalPaid.add(paidAsOf);
                BigDecimal creditAmount = creditNoteRepository.sumTotalByCompanyIdAndInvoiceIdAndStatusBeforeDate(
                        companyId, invoice.getId(), CreditNoteStatus.ISSUED, endDate);
                BigDecimal refunds = creditNoteRefundRepository.sumByCompanyIdAndInvoiceIdBeforeDate(
                        companyId, invoice.getId(), endDate);
                BigDecimal allocatedFrom = creditNoteAllocationRepository
                        .sumByCompanyIdAndSourceInvoiceIdBeforeDate(
                                companyId, invoice.getId(), endDate);
                BigDecimal allocatedTo = creditNoteAllocationRepository
                        .sumByCompanyIdAndTargetInvoiceIdBeforeDate(
                                companyId, invoice.getId(), endDate);
                totalOutstanding = totalOutstanding.add(
                    invoice.getTotalAmount()
                            .subtract(paidAsOf)
                            .subtract(creditAmount == null ? BigDecimal.ZERO : creditAmount)
                            .add(refunds == null ? BigDecimal.ZERO : refunds)
                            .add(allocatedFrom == null ? BigDecimal.ZERO : allocatedFrom)
                            .subtract(allocatedTo == null ? BigDecimal.ZERO : allocatedTo)
                );
            }
        }
        for (CreditNote note : issuedCreditNotes(startDate, endDate)) {
            totalRevenue = totalRevenue.subtract(note.getTotalAmount());
        }

        Map<String, BigDecimal> report = new HashMap<>();
        report.put("totalRevenue", totalRevenue);
        report.put("totalPaid", totalPaid);
        report.put("totalOutstanding", totalOutstanding);
        report.put("invoiceCount", BigDecimal.valueOf(invoiceCount));

        return report;
    }

    public Map<String, Object> getAgingAnalysis() {
        return getAgingAnalysis(LocalDate.now());
    }

    public Map<String, Object> getAgingAnalysis(LocalDate asOf) {
        return getAgingReport(asOf).totals();
    }

    public List<Map<String, Object>> getAgingSummary(LocalDate asOf) {
        return getAgingReport(asOf).customers();
    }

    public AgingReport getAgingReport(LocalDate asOf) {
        LocalDate reportDate = asOf == null ? LocalDate.now() : asOf;
        Map<Long, Map<String, Object>> byCustomer = new LinkedHashMap<>();
        Long companyId = companyContext.requireCompanyId();
        List<Invoice> invoices = invoiceRepository.findByCompanyIdAndInvoiceDateLessThanEqualOrderByInvoiceDateAsc(
                companyId, reportDate);

        for (Invoice invoice : invoices) {
            if (invoice.getCustomer() == null || invoice.getDueDate() == null
                    || !isIssuedAsOf(invoice, reportDate)) continue;
            BigDecimal outstanding = invoice.getTotalAmount().subtract(paidAmountAsOf(invoice, reportDate));
            BigDecimal credits = creditNoteRepository.sumTotalByCompanyIdAndInvoiceIdAndStatusBeforeDate(
                    companyId, invoice.getId(), CreditNoteStatus.ISSUED, reportDate);
            BigDecimal refunds = creditNoteRefundRepository.sumByCompanyIdAndInvoiceIdBeforeDate(
                    companyId, invoice.getId(), reportDate);
            BigDecimal allocatedFrom = creditNoteAllocationRepository
                    .sumByCompanyIdAndSourceInvoiceIdBeforeDate(companyId, invoice.getId(), reportDate);
            BigDecimal allocatedTo = creditNoteAllocationRepository
                    .sumByCompanyIdAndTargetInvoiceIdBeforeDate(companyId, invoice.getId(), reportDate);
            outstanding = outstanding.subtract(credits == null ? BigDecimal.ZERO : credits)
                    .add(refunds == null ? BigDecimal.ZERO : refunds)
                    .add(allocatedFrom == null ? BigDecimal.ZERO : allocatedFrom)
                    .subtract(allocatedTo == null ? BigDecimal.ZERO : allocatedTo);
            if (outstanding.signum() <= 0) {
                continue;
            }
            Map<String, Object> row = byCustomer.computeIfAbsent(invoice.getCustomer().getId(), id -> {
                Map<String, Object> values = new LinkedHashMap<>();
                values.put("customerName", invoice.getCustomer().getBusinessName());
                values.put("current", BigDecimal.ZERO);
                values.put("days1To30", BigDecimal.ZERO);
                values.put("days31To60", BigDecimal.ZERO);
                values.put("days61To90", BigDecimal.ZERO);
                values.put("over90", BigDecimal.ZERO);
                values.put("total", BigDecimal.ZERO);
                return values;
            });

            long overdueDays = java.time.temporal.ChronoUnit.DAYS.between(invoice.getDueDate(), reportDate);
            String bucket = overdueDays <= 0 ? "current"
                    : overdueDays <= 30 ? "days1To30"
                    : overdueDays <= 60 ? "days31To60"
                    : overdueDays <= 90 ? "days61To90"
                    : "over90";
            addToAmount(row, bucket, outstanding);
            addToAmount(row, "total", outstanding);
        }

        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("current", BigDecimal.ZERO);
        totals.put("30Days", BigDecimal.ZERO);
        totals.put("60Days", BigDecimal.ZERO);
        totals.put("61To90Days", BigDecimal.ZERO);
        totals.put("90DaysPlus", BigDecimal.ZERO);
        totals.put("totalOutstanding", BigDecimal.ZERO);

        for (Map<String, Object> row : byCustomer.values()) {
            addToAmount(totals, "current", (BigDecimal) row.get("current"));
            addToAmount(totals, "30Days", (BigDecimal) row.get("days1To30"));
            addToAmount(totals, "60Days", (BigDecimal) row.get("days31To60"));
            addToAmount(totals, "61To90Days", (BigDecimal) row.get("days61To90"));
            addToAmount(totals, "90DaysPlus", (BigDecimal) row.get("over90"));
            addToAmount(totals, "totalOutstanding", (BigDecimal) row.get("total"));
        }
        return new AgingReport(totals, new ArrayList<>(byCustomer.values()));
    }

    private void addToAmount(Map<String, Object> values, String key, BigDecimal amount) {
        values.put(key, ((BigDecimal) values.get(key)).add(amount));
    }

    public record AgingReport(Map<String, Object> totals, List<Map<String, Object>> customers) {
    }

    public Map<String, Object> getInvoiceStatusSummary() {
        Map<String, Object> summary = new HashMap<>();

        Long companyId = companyContext.requireCompanyId();
        summary.put("draft", invoiceRepository.findByCompanyIdAndStatusOrderByInvoiceNumberDesc(companyId, InvoiceStatus.DRAFT).size());
        summary.put("sent", invoiceRepository.findByCompanyIdAndStatusOrderByInvoiceNumberDesc(companyId, InvoiceStatus.SENT).size());
        summary.put("viewed", invoiceRepository.findByCompanyIdAndStatusOrderByInvoiceNumberDesc(companyId, InvoiceStatus.VIEWED).size());
        summary.put("partiallyPaid", invoiceRepository.findByCompanyIdAndStatusOrderByInvoiceNumberDesc(companyId, InvoiceStatus.PARTIALLY_PAID).size());
        summary.put("paid", invoiceRepository.findByCompanyIdAndStatusOrderByInvoiceNumberDesc(companyId, InvoiceStatus.PAID).size());
        summary.put("credited", invoiceRepository.findByCompanyIdAndStatusOrderByInvoiceNumberDesc(companyId, InvoiceStatus.CREDITED).size());
        summary.put("overdue", invoiceRepository.findByCompanyIdAndStatusOrderByInvoiceNumberDesc(companyId, InvoiceStatus.OVERDUE).size());
        summary.put("cancelled", invoiceRepository.findByCompanyIdAndStatusOrderByInvoiceNumberDesc(companyId, InvoiceStatus.CANCELLED).size());
        summary.put("refunded", invoiceRepository.findByCompanyIdAndStatusOrderByInvoiceNumberDesc(companyId, InvoiceStatus.REFUNDED).size());

        return summary;
    }

    public Map<String, BigDecimal> getTaxSummary(LocalDate startDate, LocalDate endDate) {
        requireValidDateRange(startDate, endDate);
        Long companyId = companyContext.requireCompanyId();
        List<Invoice> invoices = invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                companyId, startDate, endDate);

        BigDecimal totalGst = BigDecimal.ZERO;
        BigDecimal totalHst = BigDecimal.ZERO;
        BigDecimal totalQst = BigDecimal.ZERO;
        BigDecimal totalOther = BigDecimal.ZERO;

        for (Invoice invoice : invoices) {
            if (isIssuedAsOf(invoice, endDate)) {
                totalGst = totalGst.add(invoice.getGstAmount() != null ? invoice.getGstAmount() : BigDecimal.ZERO);
                totalHst = totalHst.add(invoice.getHstAmount() != null ? invoice.getHstAmount() : BigDecimal.ZERO);
                totalQst = totalQst.add(invoice.getQstAmount() != null ? invoice.getQstAmount() : BigDecimal.ZERO);
                totalOther = totalOther.add(invoice.getOtherTaxAmount());
            }
        }
        for (CreditNote note : issuedCreditNotes(startDate, endDate)) {
            totalGst = totalGst.subtract(zero(note.getGstAmount()));
            totalHst = totalHst.subtract(zero(note.getHstAmount()));
            totalQst = totalQst.subtract(zero(note.getQstAmount()));
            totalOther = totalOther.subtract(zero(note.getOtherTaxAmount()));
        }

        Map<String, BigDecimal> taxReport = new HashMap<>();
        taxReport.put("totalGst", totalGst);
        taxReport.put("totalHst", totalHst);
        taxReport.put("totalQst", totalQst);
        taxReport.put("totalOther", totalOther);
        taxReport.put("totalTax", totalGst.add(totalHst).add(totalQst).add(totalOther));

        return taxReport;
    }

    private List<CreditNote> issuedCreditNotes(LocalDate startDate, LocalDate endDate) {
        return creditNoteRepository.findByCompanyIdAndStatusAndCreditNoteDateBetweenOrderByCreditNoteDateDescIdDesc(
                companyContext.requireCompanyId(), CreditNoteStatus.ISSUED, startDate, endDate);
    }

    private BigDecimal zero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private BigDecimal paidAmountAsOf(Invoice invoice, LocalDate asOf) {
        BigDecimal paid = zero(invoice.getOpeningPaidAmount());
        for (Payment payment : paymentRepository.findByCompanyIdAndInvoiceId(
                companyContext.requireCompanyId(), invoice.getId())) {
            if (payment.getPaymentDate() != null && !payment.getPaymentDate().isAfter(asOf)
                    && payment.getStatus() == PaymentStatus.COMPLETED) {
                paid = paid.add(zero(payment.getAmount()));
            }
        }
        return paid;
    }

    private boolean isIssuedAsOf(Invoice invoice, LocalDate asOf) {
        if (invoice.getInvoiceDate() == null || invoice.getInvoiceDate().isAfter(asOf)
                || invoice.getStatus() == null || invoice.getStatus() == InvoiceStatus.DRAFT) {
            return false;
        }
        return invoice.getStatus() != InvoiceStatus.CANCELLED
                || invoice.getCancelledAt() != null
                && invoice.getCancelledAt().toLocalDate().isAfter(asOf);
    }

    private void requireValidDateRange(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null || startDate.isAfter(endDate)) {
            throw new IllegalArgumentException("A valid report date range is required");
        }
    }
}
