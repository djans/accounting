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
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql=")
@Transactional
@WithMockUser(username = "test-admin@example.test", roles = "ADMIN")
class PurchaseCycleAccountingIntegrationTest {

    @Autowired private CurrentCompanyContext companyContext;
    @Autowired private BillRepository billRepository;
    @Autowired private VendorRepository vendorRepository;
    @Autowired private ChartOfAccountRepository accountRepository;
    @Autowired private ChartOfAccountService accountService;
    @Autowired private GeneralJournalRepository journalRepository;
    @Autowired private FiscalYearService fiscalYearService;
    @Autowired private BillService billService;
    @Autowired private BillPostingService billPostingService;
    @Autowired private BillPaymentService billPaymentService;

    @Test
    void billAndSuccessivePaymentsPostOnceRejectOverpaymentAndReverseBeforeCancellation() {
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Company company = companyContext.requireCompany();
        Vendor vendor = vendor(suffix, company);
        vendor = vendorRepository.save(vendor);

        ChartOfAccount payable = ensureAccount(BillPostingService.AP_ACCOUNT,
                "Accounts payable", AccountType.LIABILITY);
        ChartOfAccount expense = ensureAccount(BillPostingService.DEFAULT_EXPENSE,
                "Purchase expense", AccountType.EXPENSE);
        ChartOfAccount bank = account("PURCHASE-BANK-" + suffix, AccountType.ASSET);

        LocalDate billDate = LocalDate.now().minusDays(7);
        FiscalYear fiscalYear = new FiscalYear();
        fiscalYear.setLabel("Purchase cycle test FY " + suffix);
        fiscalYear.setStartDate(billDate.withDayOfYear(1));
        fiscalYear.setEndDate(billDate.withDayOfYear(billDate.lengthOfYear()));
        fiscalYear.setStatus(FiscalYearStatus.OPEN);
        fiscalYearService.createFiscalYear(fiscalYear);

        Bill bill = new Bill();
        bill.setCompany(company);
        bill.setVendor(vendor);
        bill.setBillNumber("PURCHASE-CYCLE-" + suffix);
        bill.setBillDate(billDate);
        bill.setDueDate(billDate.plusDays(30));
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
        item.setDescription("Purchase cycle test item");
        item.setQuantity(BigDecimal.ONE);
        item.setUnitPrice(new BigDecimal("100.00"));
        bill.getLineItems().add(item);
        bill = billRepository.save(bill);
        Long billId = bill.getId();

        Bill received = billService.markBillAsReceived(billId);
        billPostingService.postBill(received);
        assertEquals(1L, journalRepository.findAllByCompanyId(company.getId()).stream()
                .filter(journal -> ("BILL-" + billId).equals(journal.getReference())).count());
        assertJournalBalanced(company.getId(), "BILL-" + billId);
        List<Long> paymentIds = new ArrayList<>();
        assertMoney("100.00", payableBalance(company.getId(), payable.getAccountNumber(), billId, paymentIds));
        assertMoney("100.00", ledgerBalance(company.getId(), expense.getAccountNumber(), billId, paymentIds, false));
        assertMoney("0.00", ledgerBalance(company.getId(), bank.getAccountNumber(), billId, paymentIds, false));

        BillPayment first = payment(billId, bank, "PURCHASE-PAY-1-" + suffix, "40.00", billDate.plusDays(1));
        first = billPaymentService.recordPayment(first);
        paymentIds.add(first.getId());
        assertJournalBalanced(company.getId(), "BILLPAYMENT-" + first.getId());
        assertMoney("60.00", payableBalance(company.getId(), payable.getAccountNumber(), billId, paymentIds));
        assertMoney("-40.00", ledgerBalance(company.getId(), bank.getAccountNumber(), billId, paymentIds, false));

        BillPayment second = payment(billId, bank, "PURCHASE-PAY-2-" + suffix, "35.00", billDate.plusDays(2));
        second = billPaymentService.recordPayment(second);
        paymentIds.add(second.getId());
        assertJournalBalanced(company.getId(), "BILLPAYMENT-" + second.getId());
        assertMoney("25.00", payableBalance(company.getId(), payable.getAccountNumber(), billId, paymentIds));
        assertMoney("-75.00", ledgerBalance(company.getId(), bank.getAccountNumber(), billId, paymentIds, false));

        BillPayment third = payment(billId, bank, "PURCHASE-PAY-3-" + suffix, "25.00", billDate.plusDays(3));
        third = billPaymentService.recordPayment(third);
        paymentIds.add(third.getId());
        assertJournalBalanced(company.getId(), "BILLPAYMENT-" + third.getId());
        Bill paid = billRepository.findByIdAndCompanyId(billId, company.getId()).orElseThrow();
        assertEquals(BillStatus.PAID, paid.getStatus());
        assertMoney("0.00", payableBalance(company.getId(), payable.getAccountNumber(), billId, paymentIds));
        assertMoney("-100.00", ledgerBalance(company.getId(), bank.getAccountNumber(), billId, paymentIds, false));
        assertThrows(IllegalStateException.class, () -> billPaymentService.recordPayment(
                payment(billId, bank, "PURCHASE-PAY-OVER-" + suffix, "0.01", billDate.plusDays(4))));

        billPaymentService.refundPayment(third.getId());
        billPaymentService.refundPayment(second.getId());
        billPaymentService.refundPayment(first.getId());
        assertMoney("0.00", billRepository.findByIdAndCompanyId(billId, company.getId())
                .orElseThrow().getPaidAmount());
        assertMoney("100.00", payableBalance(company.getId(), payable.getAccountNumber(), billId, paymentIds));
        assertMoney("0.00", ledgerBalance(company.getId(), bank.getAccountNumber(), billId, paymentIds, false));

        billService.cancelBill(billId, "Corrected vendor document");
        assertMoney("0.00", payableBalance(company.getId(), payable.getAccountNumber(), billId, paymentIds));
        assertMoney("0.00", ledgerBalance(company.getId(), expense.getAccountNumber(), billId, paymentIds, false));
        assertEquals(BillStatus.CANCELLED, billRepository.findByIdAndCompanyId(billId, company.getId())
                .orElseThrow().getStatus());
    }

    private BigDecimal payableBalance(Long companyId, String accountNumber, Long billId, List<Long> paymentIds) {
        return ledgerBalance(companyId, accountNumber, billId, paymentIds, true);
    }

    private void assertJournalBalanced(Long companyId, String reference) {
        GeneralJournal journal = journalRepository.findByCompanyIdAndReference(companyId, reference).orElseThrow();
        BigDecimal debits = journal.getEntries().stream()
                .map(JournalEntry::getDebit).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal credits = journal.getEntries().stream()
                .map(JournalEntry::getCredit).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertMoney(debits.toPlainString(), credits);
    }

    private BigDecimal ledgerBalance(Long companyId, String accountNumber, Long billId,
                                     List<Long> paymentIds, boolean creditNormal) {
        BigDecimal balance = BigDecimal.ZERO;
        java.util.Set<String> references = new java.util.HashSet<>();
        references.add("BILL-" + billId);
        for (Long paymentId : paymentIds) {
            references.add("BILLPAYMENT-" + paymentId);
        }
        for (String reference : List.copyOf(references)) {
            journalRepository.findByCompanyIdAndReference(companyId, reference)
                    .ifPresent(original -> references.add("Reversal of " + original.getJournalNumber()));
        }
        for (GeneralJournal journal : journalRepository.findAllByCompanyId(companyId)) {
            if (!references.contains(journal.getReference())) continue;
            for (JournalEntry entry : journal.getEntries()) {
                if (accountNumber.equals(entry.getAccount().getAccountNumber())) {
                    balance = balance.add(creditNormal ? entry.getCredit().subtract(entry.getDebit())
                            : entry.getDebit().subtract(entry.getCredit()));
                }
            }
        }
        return balance;
    }

    private BillPayment payment(Long billId, ChartOfAccount bank, String transaction, String amount, LocalDate date) {
        Bill reference = new Bill();
        reference.setId(billId);
        BillPayment payment = new BillPayment();
        payment.setBill(reference);
        payment.setBankAccount(bank);
        payment.setAmount(new BigDecimal(amount));
        payment.setPaymentDate(date);
        payment.setPaymentMethod(PaymentMethod.BANK_TRANSFER);
        payment.setTransactionId(transaction);
        return payment;
    }

    private Vendor vendor(String suffix, Company company) {
        Vendor vendor = new Vendor();
        vendor.setCompany(company);
        vendor.setName("Purchase cycle vendor " + suffix);
        vendor.setBusinessName("Purchase cycle vendor " + suffix);
        vendor.setEmail("purchase-cycle-" + suffix.toLowerCase() + "@example.test");
        vendor.setAddress("1 Purchase Street");
        vendor.setCity("Montréal");
        vendor.setProvince("QC");
        vendor.setPostalCode("H0H 0H0");
        vendor.setCountry("Canada");
        return vendor;
    }

    private ChartOfAccount ensureAccount(String number, String name, AccountType type) {
        return accountRepository.findByCompanyIdAndAccountNumber(companyContext.requireCompanyId(), number)
                .orElseGet(() -> {
                    ChartOfAccount account = new ChartOfAccount();
                    account.setAccountNumber(number);
                    account.setAccountName(name);
                    account.setAccountType(type);
                    account.setDescription("Purchase cycle accounting test fixture");
                    return accountService.createAccount(account);
                });
    }

    private ChartOfAccount account(String number, AccountType type) {
        ChartOfAccount account = new ChartOfAccount();
        account.setAccountNumber(number);
        account.setAccountName(number);
        account.setAccountType(type);
        account.setCategory(AccountCategory.BANK);
        account.setDescription("Purchase cycle accounting test fixture");
        return accountService.createAccount(account);
    }

    private void assertMoney(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }
}
