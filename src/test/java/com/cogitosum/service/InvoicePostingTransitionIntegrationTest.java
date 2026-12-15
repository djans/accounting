package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.CustomerRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import com.cogitosum.repository.InvoiceRepository;
import com.cogitosum.repository.FiscalYearRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql=")
@WithMockUser(username = "test-admin@example.test", roles = "ADMIN")
class InvoicePostingTransitionIntegrationTest {

    @Autowired private CurrentCompanyContext companyContext;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private InvoiceRepository invoiceRepository;
    @Autowired private FiscalYearRepository fiscalYearRepository;
    @Autowired private GeneralJournalRepository journalRepository;
    @Autowired private ChartOfAccountRepository accountRepository;
    @Autowired private ChartOfAccountService accountService;
    @Autowired private FiscalYearService fiscalYearService;
    @Autowired private InvoiceService invoiceService;
    private Long fiscalYearId;
    private final java.util.List<Long> invoiceIds = new java.util.ArrayList<>();
    private final java.util.List<Long> customerIds = new java.util.ArrayList<>();

    @AfterEach
    void cleanUpFixtures() {
        invoiceIds.forEach(invoiceRepository::deleteById);
        customerIds.forEach(customerRepository::deleteById);
        if (fiscalYearId != null) {
            fiscalYearRepository.deleteById(fiscalYearId);
        }
    }

    @Test
    void issuingIntoClosedOrUnconfiguredFiscalYearRollsBackInvoiceAndJournalChanges() {
        Company company = companyContext.requireCompany();
        ensureAccount(InvoicePostingService.AR_ACCOUNT, AccountType.ASSET);
        ensureAccount(InvoicePostingService.SALES_ACCOUNT, AccountType.REVENUE);

        int closedYearValue = 9100 + java.util.concurrent.ThreadLocalRandom.current().nextInt(800);
        FiscalYear closedYear = new FiscalYear();
        closedYear.setLabel("Closed invoice posting test " + UUID.randomUUID());
        closedYear.setStartDate(LocalDate.of(closedYearValue, 1, 1));
        closedYear.setEndDate(LocalDate.of(closedYearValue, 12, 31));
        closedYear.setStatus(FiscalYearStatus.CLOSED);
        fiscalYearId = fiscalYearService.createFiscalYear(closedYear).getId();

        assertIssueRejected(company, LocalDate.of(closedYearValue, 6, 15), "CLOSED-FY");
        assertIssueRejected(company, LocalDate.of(closedYearValue + 1, 6, 15), "NO-OPEN-FY");
    }

    private void assertIssueRejected(Company company, LocalDate invoiceDate, String label) {
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Customer customer = new Customer();
        customer.setCompany(company);
        customer.setName("Posting transition customer " + suffix);
        customer.setBusinessName("Posting transition customer " + suffix);
        customer.setEmail("posting-transition-" + suffix.toLowerCase() + "@example.test");
        customer.setAddress("1 Posting Street");
        customer.setCity("Montréal");
        customer.setProvince("QC");
        customer.setPostalCode("H0H 0H0");
        customer.setCountry("Canada");
        customer = customerRepository.save(customer);
        customerIds.add(customer.getId());

        Invoice invoice = new Invoice();
        invoice.setCompany(company);
        invoice.setCustomer(customer);
        invoice.setInvoiceNumber("POSTING-FAIL-" + suffix);
        invoice.setInvoiceDate(invoiceDate);
        invoice.setDueDate(invoiceDate.plusDays(30));
        invoice.setStatus(InvoiceStatus.DRAFT);
        invoice.setSubtotal(new BigDecimal("100.00"));
        invoice.setGstAmount(BigDecimal.ZERO);
        invoice.setHstAmount(BigDecimal.ZERO);
        invoice.setQstAmount(BigDecimal.ZERO);
        invoice.setOtherTaxAmount(BigDecimal.ZERO);
        invoice.setTotalAmount(new BigDecimal("100.00"));
        invoice.setTaxLines(List.of());
        invoice = invoiceRepository.save(invoice);
        Long invoiceId = invoice.getId();
        invoiceIds.add(invoiceId);

        assertThrows(IllegalStateException.class, () -> invoiceService.markInvoiceAsSent(invoiceId));

        Invoice unchanged = invoiceRepository.findByIdAndCompanyId(
                invoiceId, company.getId()).orElseThrow();
        assertEquals(InvoiceStatus.DRAFT, unchanged.getStatus(), label);
        assertTrue(journalRepository.findByCompanyIdAndReference(
                company.getId(), "INVOICE-" + invoiceId).isEmpty(), label);
    }

    private ChartOfAccount ensureAccount(String number, AccountType type) {
        return accountRepository.findByCompanyIdAndAccountNumber(companyContext.requireCompanyId(), number)
                .orElseGet(() -> {
                    ChartOfAccount account = new ChartOfAccount();
                    account.setAccountNumber(number);
                    account.setAccountName(number);
                    account.setAccountType(type);
                    account.setDescription("Posting transition integration fixture");
                    return accountService.createAccount(account);
                });
    }
}
