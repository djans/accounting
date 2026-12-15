package com.cogitosum.service;

import com.cogitosum.entity.Bill;
import com.cogitosum.entity.BillStatus;
import com.cogitosum.entity.BillPayment;
import com.cogitosum.entity.PaymentStatus;
import com.cogitosum.repository.BillPaymentRepository;
import com.cogitosum.repository.BillRepository;
import com.cogitosum.repository.SupplierCreditAllocationRepository;
import com.cogitosum.repository.SupplierCreditNoteRepository;
import com.cogitosum.repository.SupplierCreditRefundRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class VendorAgingReportService {
    private final BillRepository billRepository;
    private final BillPaymentRepository billPaymentRepository;
    private final SupplierCreditNoteRepository supplierCreditNoteRepository;
    private final SupplierCreditAllocationRepository supplierCreditAllocationRepository;
    private final SupplierCreditRefundRepository supplierCreditRefundRepository;
    private final CurrentCompanyContext companyContext;

    public VendorAgingReportService(BillRepository billRepository, BillPaymentRepository billPaymentRepository,
                                   SupplierCreditNoteRepository supplierCreditNoteRepository,
                                   SupplierCreditAllocationRepository supplierCreditAllocationRepository,
                                   SupplierCreditRefundRepository supplierCreditRefundRepository,
                                   CurrentCompanyContext companyContext) {
        this.billRepository = billRepository;
        this.billPaymentRepository = billPaymentRepository;
        this.supplierCreditNoteRepository = supplierCreditNoteRepository;
        this.supplierCreditAllocationRepository = supplierCreditAllocationRepository;
        this.supplierCreditRefundRepository = supplierCreditRefundRepository;
        this.companyContext = companyContext;
    }

    public AgingReport getAgingReport(LocalDate asOf) {
        LocalDate reportDate = asOf == null ? LocalDate.now() : asOf;
        Long companyId = companyContext.requireCompanyId();
        Map<Long, Map<String, Object>> byVendor = new LinkedHashMap<>();
        for (Bill bill : billRepository.findAllByCompanyIdOrderByBillNumberDesc(companyId)) {
            if (bill.getBillDate().isAfter(reportDate) || bill.getDueDate() == null
                    || bill.getStatus() == BillStatus.DRAFT || bill.getStatus() == BillStatus.CANCELLED) {
                continue;
            }
            BigDecimal paidAsOf = billPaymentRepository.findByCompanyIdAndBillId(companyId, bill.getId()).stream()
                    .filter(payment -> payment.getPaymentDate() != null
                            && !payment.getPaymentDate().isAfter(reportDate)
                            && (payment.getStatus() == PaymentStatus.PENDING
                            || payment.getStatus() == PaymentStatus.COMPLETED))
                    .map(BillPayment::getAmount)
                    .map(this::zero)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal creditedAsOf = supplierCreditNoteRepository
                    .sumIssuedBySourceBillThroughDate(companyId, bill.getId(), reportDate);
            creditedAsOf = zero(creditedAsOf)
                    .subtract(zero(supplierCreditRefundRepository
                            .sumBySourceBillThroughDate(companyId, bill.getId(), reportDate)))
                    .subtract(zero(supplierCreditAllocationRepository
                            .sumAllocatedFromSourceBillThroughDate(companyId, bill.getId(), reportDate)))
                    .add(zero(supplierCreditAllocationRepository
                            .sumAllocatedToBillThroughDate(companyId, bill.getId(), reportDate)));
            BigDecimal open = zero(bill.getTotalAmount()).subtract(paidAsOf)
                    .subtract(creditedAsOf);
            if (open.signum() <= 0) continue;

            Map<String, Object> row = byVendor.computeIfAbsent(bill.getVendor().getId(), ignored -> {
                Map<String, Object> values = new LinkedHashMap<>();
                values.put("vendorName", bill.getVendor().getBusinessName());
                values.put("current", BigDecimal.ZERO);
                values.put("days1To30", BigDecimal.ZERO);
                values.put("days31To60", BigDecimal.ZERO);
                values.put("days61To90", BigDecimal.ZERO);
                values.put("over90", BigDecimal.ZERO);
                values.put("total", BigDecimal.ZERO);
                return values;
            });
            long overdueDays = ChronoUnit.DAYS.between(bill.getDueDate(), reportDate);
            String bucket = overdueDays <= 0 ? "current"
                    : overdueDays <= 30 ? "days1To30"
                    : overdueDays <= 60 ? "days31To60"
                    : overdueDays <= 90 ? "days61To90"
                    : "over90";
            add(row, bucket, open);
            add(row, "total", open);
        }

        Map<String, Object> totals = new LinkedHashMap<>();
        for (String bucket : List.of("current", "days1To30", "days31To60", "days61To90", "over90", "total")) {
            totals.put(bucket, BigDecimal.ZERO);
        }
        for (Map<String, Object> row : byVendor.values()) {
            for (String bucket : List.of("current", "days1To30", "days31To60", "days61To90", "over90", "total")) {
                add(totals, bucket, (BigDecimal) row.get(bucket));
            }
        }
        return new AgingReport(reportDate, totals, new ArrayList<>(byVendor.values()));
    }

    private void add(Map<String, Object> values, String key, BigDecimal amount) {
        values.put(key, ((BigDecimal) values.get(key)).add(amount));
    }

    private BigDecimal zero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    public record AgingReport(LocalDate asOf, Map<String, Object> totals, List<Map<String, Object>> vendors) {}
}
