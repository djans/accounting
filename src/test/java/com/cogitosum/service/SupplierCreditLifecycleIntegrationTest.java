package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.*;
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
class SupplierCreditLifecycleIntegrationTest {
    @Autowired private CurrentCompanyContext companyContext;
    @Autowired private VendorRepository vendorRepository;
    @Autowired private BillRepository billRepository;
    @Autowired private ChartOfAccountRepository accountRepository;
    @Autowired private ChartOfAccountService accountService;
    @Autowired private BillService billService;
    @Autowired private BillPaymentService billPaymentService;
    @Autowired private SupplierCreditService supplierCreditService;
    @Autowired private SupplierCreditNoteRepository supplierCreditNoteRepository;
    @Autowired private GeneralJournalRepository journalRepository;
    @Autowired private FiscalYearService fiscalYearService;
    @Autowired private TaxAgencyRepository taxAgencyRepository;
    @Autowired private TaxFilingService taxFilingService;
    @Autowired private VendorAgingReportService vendorAgingReportService;
    @Autowired private AccountingReportService accountingReportService;

    @Test
    void sourceLinkedCreditsAllocateAndRefundWithoutDoublePostingAndKeepTaxSnapshot() {
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Company company = companyContext.requireCompany();
        Vendor vendor = vendor(suffix, company);
        vendor = vendorRepository.save(vendor);
        ChartOfAccount expense = ensureAccount(BillPostingService.DEFAULT_EXPENSE, "Purchase expense",
                AccountType.EXPENSE);
        ChartOfAccount payable = ensureAccount(BillPostingService.AP_ACCOUNT, "Accounts payable",
                AccountType.LIABILITY);
        ensureAccount("2100", "GST payable", AccountType.LIABILITY);
        ChartOfAccount itc = ensureAccount(BillPostingService.TPS_ITC, "GST recoverable", AccountType.ASSET);
        ChartOfAccount bank = account("SUPPLIER-CREDIT-BANK-" + suffix, AccountType.ASSET);
        LocalDate billDate = LocalDate.now().minusDays(4);
        openFiscalYear(billDate, suffix);

        Bill source = receivedBill(vendor, expense, "SOURCE-" + suffix, billDate,
                new BigDecimal("60.00"), new BigDecimal("40.00"), true);
        Bill target = receivedBill(vendor, expense, "TARGET-" + suffix, billDate,
                new BigDecimal("100.00"), BigDecimal.ZERO, false);
        BillLineItem firstLine = source.getLineItems().get(0);
        BillLineItem secondLine = source.getLineItems().get(1);
        SupplierCreditNote first = supplierCreditService.issue(new SupplierCreditService.CreateRequest(
                source.getId(), "SCN-1-" + suffix, billDate.plusDays(1), "Returned items",
                java.util.List.of(
                        new SupplierCreditService.CreditLineRequest(firstLine.getId(), "Returned part A",
                                new BigDecimal("20.00")),
                        new SupplierCreditService.CreditLineRequest(secondLine.getId(), "Returned part B",
                                new BigDecimal("20.00")))));

        assertEquals(SupplierCreditStatus.ISSUED, first.getStatus());
        assertMoney("40.00", first.getSubtotal());
        assertMoney("2.00", first.getTaxLines().stream()
                .filter(line -> "GST".equals(line.getTaxItemCode())).findFirst().orElseThrow().getTaxAmount());
        assertMoney("4.00", first.getTaxLines().stream()
                .filter(line -> "OTHER".equals(line.getTaxItemCode())).findFirst().orElseThrow().getTaxAmount());
        assertNull(first.getTaxLines().get(0).getTaxItem(),
                "Imported snapshot without a linked TaxItem must remain valid");
        assertMoney("46.00", first.getTotalAmount());
        assertMoney("46.00", source.getCreditedAmount());
        assertJournalBalanced(company.getId(), "SUPPLIER-CREDIT-" + first.getId());

        GeneralJournal creditJournal = journal("SUPPLIER-CREDIT-" + first.getId(), company.getId());
        assertEquals(1, creditJournal.getEntries().stream()
                .filter(entry -> entry.getAccount().getId().equals(itc.getId())
                        && entry.getCredit().compareTo(new BigDecimal("2.00")) == 0).count());
        assertMoney("44.00", creditJournal.getEntries().stream()
                .filter(entry -> entry.getAccount().getId().equals(expense.getId()))
                .map(JournalEntry::getCredit).reduce(BigDecimal.ZERO, BigDecimal::add));

        TaxDocumentLine originalTax = source.getTaxLines().stream()
                .filter(line -> "GST".equals(line.getTaxItemCode())).findFirst().orElseThrow();
        originalTax.setTaxAmount(new BigDecimal("99.00"));
        assertMoney("2.00", supplierCreditNoteRepository.findByIdAndCompanyId(
                first.getId(), company.getId()).orElseThrow().getTaxLines().stream()
                .filter(line -> "GST".equals(line.getTaxItemCode())).findFirst().orElseThrow().getTaxAmount());
        originalTax.setTaxAmount(new BigDecimal("5.00"));

        BillPayment overpayment = new BillPayment();
        overpayment.setBill(source);
        overpayment.setBankAccount(bank);
        overpayment.setPaymentMethod(PaymentMethod.BANK_TRANSFER);
        overpayment.setTransactionId("SCN-OVERPAY-" + suffix);
        overpayment.setPaymentDate(billDate.plusDays(2));
        overpayment.setAmount(new BigDecimal("70.00"));
        assertThrows(IllegalArgumentException.class, () -> billPaymentService.recordPayment(overpayment));

        assertThrows(IllegalArgumentException.class, () -> supplierCreditService.issue(
                new SupplierCreditService.CreateRequest(source.getId(), "SCN-OVER-" + suffix,
                        billDate.plusDays(2), "Excess line",
                        java.util.List.of(new SupplierCreditService.CreditLineRequest(firstLine.getId(),
                                "Too much", new BigDecimal("41.00"))))));

        SupplierCreditAllocation allocation = supplierCreditService.allocate(first.getId(), target.getId(),
                new BigDecimal("20.00"), billDate.plusDays(2));
        assertEquals(target.getId(), allocation.getTargetBill().getId());
        assertMoney("26.00", supplierCreditService.remainingCredit(first.getId()));
        assertMoney("26.00", source.getCreditedAmount());
        assertMoney("20.00", target.getCreditedAmount());
        assertEquals(0, journalRepository.findAllByCompanyId(company.getId()).stream()
                .filter(entry -> entry.getReference() != null
                        && entry.getReference().contains("SUPPLIER-CREDIT-ALLOCATION")).count());

        BillPayment partialPayment = new BillPayment();
        partialPayment.setBill(target);
        partialPayment.setBankAccount(bank);
        partialPayment.setPaymentMethod(PaymentMethod.BANK_TRANSFER);
        partialPayment.setTransactionId("SCN-PARTIAL-" + suffix);
        partialPayment.setPaymentDate(billDate.plusDays(2));
        partialPayment.setAmount(new BigDecimal("30.00"));
        billPaymentService.recordPayment(partialPayment);

        SupplierCreditRefund refund = supplierCreditService.refund(first.getId(), new BigDecimal("26.00"),
                billDate.plusDays(3), bank.getId(), "REF-" + suffix, "Supplier paid the remaining credit");
        assertNotNull(refund.getJournalId());
        assertMoney("0.00", supplierCreditService.remainingCredit(first.getId()));
        assertMoney("0.00", source.getCreditedAmount());
        assertMoney("20.00", target.getCreditedAmount());
        assertJournalBalanced(company.getId(), "SUPPLIER-CREDIT-REFUND-" + refund.getId());
        assertThrows(IllegalArgumentException.class, () -> supplierCreditService.refund(first.getId(),
                new BigDecimal("0.01"), billDate.plusDays(3), bank.getId(),
                "REF-EXTRA-" + suffix, "Should exceed available credit"));

        SupplierCreditNote second = supplierCreditService.issue(new SupplierCreditService.CreateRequest(
                source.getId(), "SCN-2-" + suffix, billDate.plusDays(3), "Remaining returned goods",
                java.util.List.of(
                        new SupplierCreditService.CreditLineRequest(firstLine.getId(), "Remaining part A",
                                new BigDecimal("40.00")),
                        new SupplierCreditService.CreditLineRequest(secondLine.getId(), "Remaining part B",
                                new BigDecimal("20.00")))));
        assertMoney("69.00", second.getTotalAmount());
        assertMoney("69.00", source.getCreditedAmount());
        assertJournalBalanced(company.getId(), "SUPPLIER-CREDIT-" + second.getId());
        assertMoney("96.00", payableBalance(company.getId(), payable.getId()));
        assertMoney("96.00", (BigDecimal) vendorAgingReportService.getAgingReport(LocalDate.now())
                .totals().get("total"));
        @SuppressWarnings("unchecked")
        java.util.Map<String, java.util.Map<String, Object>> trialBalanceAccounts =
                (java.util.Map<String, java.util.Map<String, Object>>) accountingReportService
                        .getTrialBalance().get("accounts");
        assertMoney("96.00", (BigDecimal) trialBalanceAccounts.get(BillPostingService.AP_ACCOUNT).get("balance"));

        TaxAgency agency = taxAgencyRepository.findByCompanyIdAndCode(company.getId(), "CRA")
                .orElseGet(() -> {
                    TaxAgency value = new TaxAgency();
                    value.setCompany(company);
                    value.setCode("CRA");
                    value.setName("Canada Revenue Agency");
                    return taxAgencyRepository.save(value);
                });
        assertMoney("0.00", taxFilingService.sumItc(agency, billDate, billDate.plusDays(5)));
        assertMoney("-5.00", taxFilingService.getItcDetail(agency, billDate, billDate.plusDays(5)).stream()
                .filter(detail -> "SUPPLIER_CREDIT".equals(detail.getType()))
                .map(com.cogitosum.dto.TaxContributionDTO::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setAgency(agency);
        period.setPeriodStart(billDate);
        period.setPeriodEnd(billDate.plusDays(5));
        assertMoney("0.00", taxFilingService.getReturnLineBreakdown(period).stream()
                .filter(line -> "PURCHASES".equals(line.type()) && "GST".equals(line.returnLine()))
                .map(com.cogitosum.dto.TaxReturnLineDTO::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private BigDecimal payableBalance(Long companyId, Long accountId) {
        return journalRepository.findAllByCompanyId(companyId).stream()
                .filter(journal -> journal.getStatus() == JournalStatus.POSTED)
                .flatMap(journal -> journal.getEntries().stream())
                .filter(entry -> entry.getAccount().getId().equals(accountId))
                .map(entry -> entry.getCredit().subtract(entry.getDebit()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private GeneralJournal journal(String reference, Long companyId) {
        return journalRepository.findByCompanyIdAndReference(companyId, reference).orElseThrow();
    }

    private void assertJournalBalanced(Long companyId, String reference) {
        GeneralJournal journal = journal(reference, companyId);
        BigDecimal debit = journal.getEntries().stream().map(JournalEntry::getDebit)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal credit = journal.getEntries().stream().map(JournalEntry::getCredit)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertMoney(debit.toPlainString(), credit);
    }

    private Bill receivedBill(Vendor vendor, ChartOfAccount expense, String number, LocalDate date,
                              BigDecimal firstAmount, BigDecimal secondAmount, boolean withTaxes) {
        Bill bill = new Bill();
        bill.setCompany(companyContext.requireCompany());
        bill.setVendor(vendor);
        bill.setBillNumber(number);
        bill.setBillDate(date);
        bill.setDueDate(date.plusDays(30));
        bill.setStatus(BillStatus.DRAFT);
        bill.setSubtotal(firstAmount.add(secondAmount));
        bill.setGstAmount(withTaxes ? new BigDecimal("5.00") : BigDecimal.ZERO);
        bill.setHstAmount(BigDecimal.ZERO);
        bill.setQstAmount(BigDecimal.ZERO);
        bill.setOtherTaxAmount(withTaxes ? new BigDecimal("10.00") : BigDecimal.ZERO);
        bill.setTotalAmount(bill.getSubtotal().add(bill.getGstAmount()).add(bill.getOtherTaxAmount()));
        if (firstAmount.signum() > 0) {
            addLine(bill, expense, "Source line one", firstAmount);
        }
        if (secondAmount.signum() > 0) {
            addLine(bill, expense, "Source line two", secondAmount);
        }
        if (withTaxes) {
            addTax(bill, "GST", "GST", new BigDecimal("5.00"), "1300");
            addTax(bill, "OTHER", "Other purchase tax", new BigDecimal("10.00"), null);
        }
        return billService.markBillAsReceived(billRepository.save(bill).getId());
    }

    private void addLine(Bill bill, ChartOfAccount expense, String description, BigDecimal amount) {
        BillLineItem line = new BillLineItem();
        line.setBill(bill);
        line.setExpenseAccount(expense);
        line.setDescription(description);
        line.setQuantity(BigDecimal.ONE);
        line.setUnitPrice(amount);
        bill.getLineItems().add(line);
    }

    private void addTax(Bill bill, String code, String name, BigDecimal amount, String itcAccount) {
        TaxDocumentLine tax = new TaxDocumentLine();
        tax.setCompany(bill.getCompany());
        tax.setBill(bill);
        tax.setTaxItemCode(code);
        tax.setTaxItemName(name);
        tax.setTaxRate(new BigDecimal("0.05000"));
        tax.setAgencyCode("CRA");
        tax.setAgencyName("Tax agency snapshot");
        tax.setPayableAccountNumber("2100");
        tax.setItcAccountNumber(itcAccount);
        tax.setPurchaseReturnLine(code);
        tax.setTaxableBase(new BigDecimal("100.00"));
        tax.setTaxAmount(amount);
        bill.getTaxLines().add(tax);
    }

    private void openFiscalYear(LocalDate date, String suffix) {
        FiscalYear year = new FiscalYear();
        year.setLabel("Supplier credit test FY " + suffix);
        year.setStartDate(date.withDayOfYear(1));
        year.setEndDate(date.withDayOfYear(date.lengthOfYear()));
        year.setStatus(FiscalYearStatus.OPEN);
        fiscalYearService.createFiscalYear(year);
    }

    private Vendor vendor(String suffix, Company company) {
        Vendor vendor = new Vendor();
        vendor.setCompany(company);
        vendor.setName("Supplier credit " + suffix);
        vendor.setBusinessName("Supplier credit " + suffix);
        vendor.setEmail("supplier-credit-" + suffix.toLowerCase() + "@example.test");
        vendor.setAddress("1 Credit Street");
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
                    account.setDescription("Supplier credit integration fixture");
                    return accountService.createAccount(account);
                });
    }

    private ChartOfAccount account(String number, AccountType type) {
        ChartOfAccount account = new ChartOfAccount();
        account.setAccountNumber(number);
        account.setAccountName(number);
        account.setAccountType(type);
        if (type == AccountType.ASSET) {
            account.setCategory(AccountCategory.BANK);
        }
        account.setDescription("Supplier credit integration fixture");
        return accountService.createAccount(account);
    }

    private void assertMoney(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "actual amount: " + actual);
    }
}
