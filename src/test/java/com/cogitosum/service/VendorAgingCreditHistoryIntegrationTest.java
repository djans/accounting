package com.cogitosum.service;

import com.cogitosum.entity.Bill;
import com.cogitosum.entity.BillStatus;
import com.cogitosum.entity.SupplierCreditAllocation;
import com.cogitosum.entity.SupplierCreditNote;
import com.cogitosum.entity.SupplierCreditStatus;
import com.cogitosum.entity.Vendor;
import com.cogitosum.repository.BillRepository;
import com.cogitosum.repository.SupplierCreditAllocationRepository;
import com.cogitosum.repository.SupplierCreditNoteRepository;
import com.cogitosum.repository.VendorRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql=")
@Transactional
@WithMockUser(username = "test-admin@example.test", roles = "ADMIN")
class VendorAgingCreditHistoryIntegrationTest {

    @Autowired private CurrentCompanyContext companyContext;
    @Autowired private VendorRepository vendorRepository;
    @Autowired private BillRepository billRepository;
    @Autowired private SupplierCreditNoteRepository supplierCreditNoteRepository;
    @Autowired private SupplierCreditAllocationRepository supplierCreditAllocationRepository;
    @Autowired private VendorAgingReportService vendorAgingReportService;

    @Test
    void allocationAfterReportDateDoesNotMoveSupplierCreditBetweenHistoricalBillBalances() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        LocalDate asOf = LocalDate.of(2026, 6, 30);
        var company = companyContext.requireCompany();
        Vendor vendor = new Vendor();
        vendor.setCompany(company);
        vendor.setName("Aging supplier " + suffix);
        vendor.setEmail("aging-" + suffix + "@example.test");
        vendor.setBusinessName("Aging supplier " + suffix);
        vendor.setAddress("1 Test Street");
        vendor.setCity("Montréal");
        vendor.setProvince("QC");
        vendor.setPostalCode("H0H 0H0");
        vendor.setCountry("Canada");
        vendor = vendorRepository.save(vendor);

        Bill source = bill(company, vendor, "AGING-SOURCE-" + suffix, "100.00", "0.00");
        Bill target = bill(company, vendor, "AGING-TARGET-" + suffix, "80.00", "20.00");
        source = billRepository.save(source);
        target = billRepository.save(target);

        SupplierCreditNote credit = new SupplierCreditNote();
        credit.setCompany(company);
        credit.setSourceBill(source);
        credit.setCreditNumber("AGING-CREDIT-" + suffix);
        credit.setCreditDate(asOf.minusDays(10));
        credit.setReason("Credit issued before report date");
        credit.setStatus(SupplierCreditStatus.ISSUED);
        credit.setSubtotal(new BigDecimal("20.00"));
        credit.setTotalAmount(new BigDecimal("20.00"));
        credit.setTotalTax(BigDecimal.ZERO);
        credit = supplierCreditNoteRepository.save(credit);

        SupplierCreditAllocation allocation = new SupplierCreditAllocation();
        allocation.setCompany(company);
        allocation.setCreditNote(credit);
        allocation.setTargetBill(target);
        allocation.setAmount(new BigDecimal("20.00"));
        allocation.setAllocationDate(asOf.plusDays(1));
        supplierCreditAllocationRepository.save(allocation);

        VendorAgingReportService.AgingReport report = vendorAgingReportService.getAgingReport(asOf);

        assertEquals(new BigDecimal("160.00"), report.totals().get("current"));
        assertEquals(new BigDecimal("160.00"), report.totals().get("total"));
    }

    private Bill bill(com.cogitosum.entity.Company company, Vendor vendor, String number,
                      String total, String credited) {
        Bill bill = new Bill();
        bill.setCompany(company);
        bill.setVendor(vendor);
        bill.setBillNumber(number);
        bill.setBillDate(LocalDate.of(2026, 6, 1));
        bill.setDueDate(LocalDate.of(2026, 7, 15));
        bill.setStatus(BillStatus.RECEIVED);
        bill.setSubtotal(new BigDecimal(total));
        bill.setGstAmount(BigDecimal.ZERO);
        bill.setHstAmount(BigDecimal.ZERO);
        bill.setQstAmount(BigDecimal.ZERO);
        bill.setOtherTaxAmount(BigDecimal.ZERO);
        bill.setTotalAmount(new BigDecimal(total));
        bill.setPaidAmount(BigDecimal.ZERO);
        bill.setCreditedAmount(new BigDecimal(credited));
        return bill;
    }
}
