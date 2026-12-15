package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.BillRepository;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import com.cogitosum.repository.VendorRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql=")
@WithMockUser(username = "test-admin@example.test", roles = "ADMIN")
class BillPostingRollbackIntegrationTest {

    @Autowired private CurrentCompanyContext companyContext;
    @Autowired private BillRepository billRepository;
    @Autowired private VendorRepository vendorRepository;
    @Autowired private ChartOfAccountRepository accountRepository;
    @Autowired private ChartOfAccountService accountService;
    @Autowired private BillService billService;
    @Autowired private GeneralJournalRepository journalRepository;

    @Test
    void failedPostingRollsBackReceiptStatusAndJournalWrites() {
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Company company = companyContext.requireCompany();
        Vendor vendor = new Vendor();
        vendor.setCompany(company);
        vendor.setName("Rollback vendor " + suffix);
        vendor.setBusinessName("Rollback vendor " + suffix);
        vendor.setEmail("rollback-" + suffix.toLowerCase() + "@example.test");
        vendor.setAddress("1 Rollback Street");
        vendor.setCity("Montréal");
        vendor.setProvince("QC");
        vendor.setPostalCode("H0H 0H0");
        vendor.setCountry("Canada");
        vendor = vendorRepository.save(vendor);

        ChartOfAccount ap = ensureAccount(BillPostingService.AP_ACCOUNT, AccountType.LIABILITY);
        ChartOfAccount expense = ensureAccount(BillPostingService.DEFAULT_EXPENSE, AccountType.EXPENSE);
        Bill bill = new Bill();
        bill.setCompany(company);
        bill.setVendor(vendor);
        bill.setBillNumber("ROLLBACK-BILL-" + suffix);
        bill.setBillDate(LocalDate.of(2199, 1, 1));
        bill.setDueDate(LocalDate.of(2199, 1, 31));
        bill.setStatus(BillStatus.DRAFT);
        bill.setSubtotal(new BigDecimal("100.00"));
        bill.setGstAmount(BigDecimal.ZERO);
        bill.setHstAmount(BigDecimal.ZERO);
        bill.setQstAmount(BigDecimal.ZERO);
        bill.setOtherTaxAmount(BigDecimal.ZERO);
        bill.setTotalAmount(new BigDecimal("100.00"));
        BillLineItem item = new BillLineItem();
        item.setBill(bill);
        item.setExpenseAccount(expense);
        item.setDescription("Rollback test item");
        item.setQuantity(BigDecimal.ONE);
        item.setUnitPrice(new BigDecimal("100.00"));
        bill.getLineItems().add(item);
        bill = billRepository.save(bill);
        Long billId = bill.getId();

        assertThrows(IllegalStateException.class, () -> billService.markBillAsReceived(billId));

        Bill unchanged = billRepository.findByIdAndCompanyId(billId, company.getId()).orElseThrow();
        assertEquals(BillStatus.DRAFT, unchanged.getStatus());
        assertTrue(journalRepository.findByCompanyIdAndReference(company.getId(), "BILL-" + billId).isEmpty());

        billRepository.delete(unchanged);
        vendorRepository.delete(vendor);
    }

    private ChartOfAccount ensureAccount(String number, AccountType type) {
        return accountRepository.findByCompanyIdAndAccountNumber(companyContext.requireCompanyId(), number)
                .orElseGet(() -> {
                    ChartOfAccount account = new ChartOfAccount();
                    account.setAccountNumber(number);
                    account.setAccountName(number);
                    account.setAccountType(type);
                    account.setDescription("Bill posting rollback test");
                    return accountService.createAccount(account);
                });
    }
}
