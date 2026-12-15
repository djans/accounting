package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.CustomerRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import com.cogitosum.repository.InvoiceRepository;
import com.cogitosum.repository.SalesQuoteRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql=")
@Transactional
@WithMockUser(username = "test-admin@example.test", roles = "ADMIN")
class SalesQuoteIntegrationTest {

    @Autowired private CurrentCompanyContext companyContext;
    @Autowired private SalesQuoteService quoteService;
    @Autowired private SalesQuoteRepository quoteRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private InvoiceRepository invoiceRepository;
    @Autowired private GeneralJournalRepository journalRepository;
    @Autowired private TaxAgencyService agencyService;
    @Autowired private TaxCodeService taxCodeService;
    @Autowired private ChartOfAccountService accountService;
    @Autowired private InvoiceService invoiceService;

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void acceptedQuoteConvertsOnceToDraftInvoiceWithoutPostingAndKeepsQuotedTaxSnapshot() {
        Company company = companyContext.requireCompany();
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Customer customer = customer(suffix, company);
        customer = customerRepository.save(customer);

        ChartOfAccount originalPayable = account("QUOTE-PAY-" + suffix, AccountType.LIABILITY);
        ChartOfAccount revisedPayable = account("QUOTE-PAY2-" + suffix, AccountType.LIABILITY);
        TaxAgency agency = new TaxAgency();
        agency.setCode("QUOTE-CRA-" + suffix);
        agency.setName("Quote tax agency " + suffix);
        agency = agencyService.createAgency(agency);

        TaxItem taxItem = new TaxItem();
        taxItem.setCode("QUOTE-GST-" + suffix);
        taxItem.setName("Quote GST " + suffix);
        taxItem.setRate(new BigDecimal("0.05000"));
        taxItem.setAgency(agency);
        taxItem.setPayableAccount(originalPayable);
        taxItem.setForSales(true);
        taxItem.setForPurchases(false);
        taxItem.setSalesReturnLine("101");
        taxItem = taxCodeService.createItem(taxItem);

        TaxGroup group = new TaxGroup();
        group.setCode("QUOTE-GROUP-" + suffix);
        group.setName("Quote tax group " + suffix);
        group.setTaxItems(List.of(taxItem));
        group = taxCodeService.createGroup(group);

        TaxCode taxCode = new TaxCode();
        taxCode.setCode("QUOTE-CODE-" + suffix);
        taxCode.setName("Quote tax code " + suffix);
        taxCode.setSalesTaxGroup(group);
        taxCode = taxCodeService.createCode(taxCode);

        LocalDate quoteDate = LocalDate.now();
        SalesQuote quote = quoteService.create(customer.getId(), "QUO-" + suffix, quoteDate,
                quoteDate.plusDays(30), 45, taxCode.getCode(), "Accepted terms",
                List.of("Consulting", "Travel"),
                List.of(new BigDecimal("2.00"), BigDecimal.ONE),
                List.of(new BigDecimal("100.00"), new BigDecimal("20.00")));
        Long quoteId = quote.getId();

        assertEquals(SalesQuoteStatus.DRAFT, quote.getStatus());
        assertMoney("220.00", quote.getSubtotal());
        assertMoney("11.00", quote.getTotalAmount().subtract(quote.getSubtotal()));
        assertEquals(1, quote.getTaxLines().size());
        assertMoney("0.05000", quote.getTaxLines().getFirst().getTaxRate());
        assertTrue(invoiceRepository.findByCompanyIdAndCustomerIdOrderByInvoiceNumberDesc(
                company.getId(), customer.getId()).isEmpty());
        assertTrue(journalRepository.findByCompanyIdAndReference(
                company.getId(), "QUOTE-" + quoteId).isEmpty());
        assertMoney("0.00", invoiceService.getCustomerBalance(customer.getId()));

        quoteService.accept(quoteId);
        assertEquals(SalesQuoteStatus.ACCEPTED, quoteRepository.findByIdAndCompanyId(
                quoteId, company.getId()).orElseThrow().getStatus());
        assertTrue(invoiceRepository.findByCompanyIdAndCustomerIdOrderByInvoiceNumberDesc(
                company.getId(), customer.getId()).isEmpty());

        TaxItem revisedItem = new TaxItem();
        revisedItem.setCode(taxItem.getCode());
        revisedItem.setName("Revised quote GST " + suffix);
        revisedItem.setRate(new BigDecimal("0.10000"));
        revisedItem.setAgency(agency);
        revisedItem.setPayableAccount(revisedPayable);
        revisedItem.setForSales(true);
        revisedItem.setForPurchases(false);
        revisedItem.setSalesReturnLine("105");
        revisedItem.setActive(true);
        taxCodeService.updateItem(taxItem.getId(), revisedItem);

        Invoice converted = quoteService.convertToInvoice(quoteId);
        Long invoiceId = converted.getId();
        entityManager.flush();
        entityManager.clear();

        SalesQuote persistedQuote = quoteRepository.findByIdAndCompanyId(quoteId, company.getId()).orElseThrow();
        Invoice persistedInvoice = invoiceRepository.findByIdAndCompanyId(invoiceId, company.getId()).orElseThrow();
        assertEquals(SalesQuoteStatus.CONVERTED, persistedQuote.getStatus());
        assertEquals(invoiceId, persistedQuote.getConvertedInvoice().getId());
        assertEquals(InvoiceStatus.DRAFT, persistedInvoice.getStatus());
        assertEquals(customer.getId(), persistedInvoice.getCustomer().getId());
        assertEquals(quoteDate, persistedInvoice.getInvoiceDate());
        assertEquals(quoteDate.plusDays(45), persistedInvoice.getDueDate());
        assertEquals("Accepted terms", persistedInvoice.getNotes());
        assertEquals(2, persistedInvoice.getLineItems().size());
        assertEquals("Consulting", persistedInvoice.getLineItems().getFirst().getDescription());
        assertMoney("220.00", persistedInvoice.getSubtotal());
        assertMoney("11.00", persistedInvoice.getTotalAmount().subtract(persistedInvoice.getSubtotal()));
        assertEquals(1, persistedInvoice.getTaxLines().size());
        TaxDocumentLine invoiceTax = persistedInvoice.getTaxLines().getFirst();
        assertMoney("0.05000", invoiceTax.getTaxRate());
        assertEquals("QUOTE-CRA-" + suffix, invoiceTax.getAgencyCode());
        assertEquals(originalPayable.getAccountNumber(), invoiceTax.getPayableAccountNumber());
        assertEquals("101", invoiceTax.getSalesReturnLine());
        assertMoney("11.00", invoiceTax.getTaxAmount());
        assertTrue(journalRepository.findByCompanyIdAndReference(
                company.getId(), "INVOICE-" + invoiceId).isEmpty());
        assertMoney("0.00", invoiceService.getCustomerBalance(customer.getId()));

        assertThrows(IllegalStateException.class, () -> quoteService.convertToInvoice(quoteId));
        assertEquals(1, invoiceRepository.findByCompanyIdAndCustomerIdOrderByInvoiceNumberDesc(
                company.getId(), customer.getId()).size());
    }

    private Customer customer(String suffix, Company company) {
        Customer customer = new Customer();
        customer.setCompany(company);
        customer.setName("Quote customer " + suffix);
        customer.setBusinessName("Quote Customer Ltd. " + suffix);
        customer.setEmail("quote-" + suffix.toLowerCase() + "@example.test");
        customer.setAddress("1 Quote Street");
        customer.setCity("Montréal");
        customer.setProvince("QC");
        customer.setPostalCode("H0H 0H0");
        customer.setCountry("Canada");
        return customer;
    }

    private ChartOfAccount account(String number, AccountType type) {
        ChartOfAccount account = new ChartOfAccount();
        account.setAccountNumber(number);
        account.setAccountName(number);
        account.setAccountType(type);
        account.setDescription("Sales quote integration fixture");
        return accountService.createAccount(account);
    }

    private void assertMoney(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }
}
