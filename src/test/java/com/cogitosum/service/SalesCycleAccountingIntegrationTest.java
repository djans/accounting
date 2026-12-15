package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.CustomerRepository;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import com.cogitosum.repository.InvoiceRepository;
import com.cogitosum.repository.PaymentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql=")
@Transactional
@WithMockUser(username = "test-admin@example.test", roles = "ADMIN")
class SalesCycleAccountingIntegrationTest {

    @Autowired private CurrentCompanyContext companyContext;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private InvoiceRepository invoiceRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private GeneralJournalRepository journalRepository;
    @Autowired private ChartOfAccountRepository accountRepository;
    @Autowired private ChartOfAccountService accountService;
    @Autowired private FiscalYearService fiscalYearService;
    @Autowired private InvoicePostingService invoicePostingService;
    @Autowired private InvoiceService invoiceService;
    @Autowired private PaymentService paymentService;

    @Test
    void invoiceIssueAndSuccessivePaymentsPostOnceAndReconcileCustomerBalance() {
        Company company = companyContext.requireCompany();
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Customer customer = new Customer();
        customer.setCompany(company);
        customer.setName("Sales cycle customer " + suffix);
        customer.setBusinessName("Sales cycle customer " + suffix);
        customer.setEmail("sales-cycle-" + suffix.toLowerCase() + "@example.test");
        customer.setAddress("1 Sales Street");
        customer.setCity("Montréal");
        customer.setProvince("QC");
        customer.setPostalCode("H0H 0H0");
        customer.setCountry("Canada");
        customer = customerRepository.save(customer);

        ChartOfAccount receivable = ensureAccount(
                InvoicePostingService.AR_ACCOUNT, "Accounts receivable", AccountType.ASSET);
        ChartOfAccount revenue = ensureAccount(
                InvoicePostingService.SALES_ACCOUNT, "Sales revenue", AccountType.REVENUE);
        ChartOfAccount bank = account("SALES-BANK-" + suffix, AccountType.ASSET);

        LocalDate invoiceDate = LocalDate.of(2097, 1, 1);
        FiscalYear fiscalYear = new FiscalYear();
        fiscalYear.setLabel("Sales cycle test FY " + suffix);
        fiscalYear.setStartDate(invoiceDate);
        fiscalYear.setEndDate(LocalDate.of(2097, 12, 31));
        fiscalYear.setStatus(FiscalYearStatus.OPEN);
        fiscalYearService.createFiscalYear(fiscalYear);

        Invoice invoice = new Invoice();
        invoice.setCompany(company);
        invoice.setCustomer(customer);
        invoice.setInvoiceNumber("SALES-CYCLE-" + suffix);
        invoice.setInvoiceDate(invoiceDate);
        invoice.setDueDate(invoiceDate.plusDays(30));
        invoice.setStatus(InvoiceStatus.SENT);
        invoice.setSubtotal(new BigDecimal("100.00"));
        invoice.setGstAmount(BigDecimal.ZERO);
        invoice.setHstAmount(BigDecimal.ZERO);
        invoice.setQstAmount(BigDecimal.ZERO);
        invoice.setOtherTaxAmount(BigDecimal.ZERO);
        invoice.setTotalAmount(new BigDecimal("100.00"));
        invoice.setTaxLines(java.util.List.of());
        invoice = invoiceRepository.save(invoice);
        Long invoiceId = invoice.getId();

        invoicePostingService.postInvoice(invoice);
        assertMoney("100.00", invoiceService.getCustomerBalance(customer.getId()));
        GeneralJournal invoiceJournal = journalRepository.findByCompanyIdAndReference(
                company.getId(), "INVOICE-" + invoiceId).orElseThrow();
        assertEquals(JournalStatus.POSTED, invoiceJournal.getStatus());
        assertEquals(1, invoiceJournal.getEntries().stream()
                .filter(entry -> entry.getAccount().getAccountNumber().equals(receivable.getAccountNumber())
                        && entry.getDebit().compareTo(new BigDecimal("100.00")) == 0)
                .count());
        assertEquals(1, invoiceJournal.getEntries().stream()
                .filter(entry -> entry.getAccount().getAccountNumber().equals(revenue.getAccountNumber())
                        && entry.getCredit().compareTo(new BigDecimal("100.00")) == 0)
                .count());

        Payment first = record(invoice, bank, "PAY-1-" + suffix, "40.00", invoiceDate.plusDays(1));
        assertMoney("40.00", invoiceRepository.findByIdAndCompanyId(invoiceId, company.getId())
                .orElseThrow().getPaidAmount());
        assertEquals(InvoiceStatus.PARTIALLY_PAID,
                invoiceRepository.findByIdAndCompanyId(invoiceId, company.getId()).orElseThrow().getStatus());
        assertMoney("60.00", invoiceService.getCustomerBalance(customer.getId()));
        assertPaymentJournal(company.getId(), first, bank, receivable, "40.00");

        Payment second = record(invoice, bank, "PAY-2-" + suffix, "35.00", invoiceDate.plusDays(2));
        Invoice partiallyPaid = invoiceRepository.findByIdAndCompanyId(invoiceId, company.getId()).orElseThrow();
        assertMoney("75.00", partiallyPaid.getPaidAmount());
        assertEquals(InvoiceStatus.PARTIALLY_PAID, partiallyPaid.getStatus());
        assertMoney("25.00", invoiceService.getCustomerBalance(customer.getId()));
        assertPaymentJournal(company.getId(), second, bank, receivable, "35.00");
        assertThrows(IllegalArgumentException.class,
                () -> record(partiallyPaid, bank, "PAY-OVER-" + suffix, "25.01", invoiceDate.plusDays(3)));
        assertEquals(2, paymentRepository.findByCompanyIdAndInvoiceId(company.getId(), invoiceId).size());

        paymentService.markPaymentAsCompleted(first.getId());
        assertMoney("75.00", invoiceRepository.findByIdAndCompanyId(invoiceId, company.getId())
                .orElseThrow().getPaidAmount());
        assertEquals(3L, journalRepository.findAllByCompanyId(company.getId()).stream()
                .filter(journal -> journal.getReference() != null
                        && (journal.getReference().equals("INVOICE-" + invoiceId)
                        || journal.getReference().equals("PAYMENT-" + first.getId())
                        || journal.getReference().equals("PAYMENT-" + second.getId())))
                .count());

        Payment finalPayment = record(partiallyPaid, bank, "PAY-3-" + suffix, "25.00", invoiceDate.plusDays(4));
        Invoice paid = invoiceRepository.findByIdAndCompanyId(invoiceId, company.getId()).orElseThrow();
        assertMoney("100.00", paid.getPaidAmount());
        assertEquals(InvoiceStatus.PAID, paid.getStatus());
        assertMoney("0.00", invoiceService.getCustomerBalance(customer.getId()));
        assertPaymentJournal(company.getId(), finalPayment, bank, receivable, "25.00");

        invoicePostingService.postInvoice(paid);
        assertEquals(4L, journalRepository.findAllByCompanyId(company.getId()).stream()
                .filter(journal -> journal.getReference() != null
                        && (journal.getReference().equals("INVOICE-" + invoiceId)
                        || journal.getReference().startsWith("PAYMENT-")))
                .count());
        assertEquals(3, paymentRepository.findByCompanyIdAndInvoiceId(company.getId(), invoiceId).size());
    }

    private Payment record(Invoice invoice, ChartOfAccount bank, String transactionId,
                           String amount, LocalDate date) {
        Payment payment = new Payment();
        payment.setInvoice(invoice);
        payment.setBankAccount(bank);
        payment.setArAccount(ensureAccount(
                PaymentPostingService.AR_ACCOUNT, "Accounts receivable", AccountType.ASSET));
        payment.setAmount(new BigDecimal(amount));
        payment.setPaymentDate(date);
        payment.setPaymentMethod(PaymentMethod.BANK_TRANSFER);
        payment.setTransactionId(transactionId);
        payment.setStatus(PaymentStatus.COMPLETED);
        return paymentService.recordPayment(payment);
    }

    private void assertPaymentJournal(Long companyId, Payment payment, ChartOfAccount bank,
                                      ChartOfAccount receivable, String amount) {
        GeneralJournal journal = journalRepository.findByCompanyIdAndReference(
                companyId, "PAYMENT-" + payment.getId()).orElseThrow();
        assertEquals(JournalStatus.POSTED, journal.getStatus());
        assertEquals(1, journal.getEntries().stream()
                .filter(entry -> entry.getAccount().getId().equals(bank.getId())
                        && entry.getDebit().compareTo(new BigDecimal(amount)) == 0)
                .count());
        assertEquals(1, journal.getEntries().stream()
                .filter(entry -> entry.getAccount().getId().equals(receivable.getId())
                        && entry.getCredit().compareTo(new BigDecimal(amount)) == 0)
                .count());
    }

    private ChartOfAccount ensureAccount(String number, String name, AccountType type) {
        ChartOfAccount account = accountRepository
                .findByCompanyIdAndAccountNumber(companyContext.requireCompanyId(), number)
                .orElse(null);
        if (account == null) {
            account = new ChartOfAccount();
            account.setAccountNumber(number);
            account.setAccountName(name);
            account.setAccountType(type);
            account.setDescription("Sales cycle accounting test fixture");
            if (PaymentPostingService.AR_ACCOUNT.equals(number)) {
                account.setCategory(AccountCategory.ACCOUNTS_RECEIVABLE);
                account.setCurrency("CAD");
            }
            return accountService.createAccount(account);
        }
        if (PaymentPostingService.AR_ACCOUNT.equals(number)) {
            account.setCategory(AccountCategory.ACCOUNTS_RECEIVABLE);
            account.setCurrency("CAD");
            accountRepository.save(account);
        }
        return account;
    }

    private ChartOfAccount account(String number, AccountType type) {
        ChartOfAccount account = new ChartOfAccount();
        account.setAccountNumber(number);
        account.setAccountName(number);
        account.setAccountType(type);
        account.setCategory(AccountCategory.BANK);
        account.setDescription("Sales cycle accounting test fixture");
        return accountService.createAccount(account);
    }

    private void assertMoney(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }
}
