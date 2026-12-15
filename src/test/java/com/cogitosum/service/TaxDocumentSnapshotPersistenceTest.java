package com.cogitosum.service;

import com.cogitosum.entity.AccountType;
import com.cogitosum.entity.Bill;
import com.cogitosum.entity.BillLineItem;
import com.cogitosum.entity.BillStatus;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.Company;
import com.cogitosum.entity.CreditNote;
import com.cogitosum.entity.Customer;
import com.cogitosum.entity.FiscalYear;
import com.cogitosum.entity.FiscalYearStatus;
import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.JournalEntry;
import com.cogitosum.entity.Invoice;
import com.cogitosum.entity.InvoiceStatus;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.entity.LineItem;
import com.cogitosum.entity.TaxAgency;
import com.cogitosum.entity.TaxCode;
import com.cogitosum.entity.TaxDocumentLine;
import com.cogitosum.entity.TaxFilingPeriod;
import com.cogitosum.entity.TaxGroup;
import com.cogitosum.entity.TaxItem;
import com.cogitosum.entity.Vendor;
import com.cogitosum.repository.BillRepository;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.CreditNoteRepository;
import com.cogitosum.repository.CustomerRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import com.cogitosum.repository.InvoiceRepository;
import com.cogitosum.repository.VendorRepository;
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

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql=")
@Transactional
@WithMockUser(username = "test-admin@example.test", roles = "ADMIN")
class TaxDocumentSnapshotPersistenceTest {

    @Autowired private CurrentCompanyContext companyContext;
    @Autowired private ChartOfAccountService accountService;
    @Autowired private TaxAgencyService agencyService;
    @Autowired private TaxCodeService taxCodeService;
    @Autowired private BillService billService;
    @Autowired private BillPostingService billPostingService;
    @Autowired private BillRepository billRepository;
    @Autowired private InvoiceService invoiceService;
    @Autowired private InvoicePostingService invoicePostingService;
    @Autowired private CreditNoteService creditNoteService;
    @Autowired private InvoiceRepository invoiceRepository;
    @Autowired private CreditNoteRepository creditNoteRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private GeneralJournalRepository journalRepository;
    @Autowired private ChartOfAccountRepository accountRepository;
    @Autowired private FiscalYearService fiscalYearService;
    @Autowired private VendorRepository vendorRepository;
    @Autowired private TaxFilingService taxFilingService;

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void persistedBillTaxSnapshotAndTotalsDoNotChangeWhenTaxItemConfigurationChanges() {
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        ChartOfAccount expenseAccount = account("SNAP-EXP-" + suffix, AccountType.EXPENSE);
        ChartOfAccount originalPayable = account("SNAP-PAY-" + suffix, AccountType.LIABILITY);
        ChartOfAccount originalItc = account("SNAP-ITC-" + suffix, AccountType.ASSET);
        ChartOfAccount revisedPayable = account("SNAP-PAY2-" + suffix, AccountType.LIABILITY);
        ChartOfAccount revisedItc = account("SNAP-ITC2-" + suffix, AccountType.ASSET);

        TaxAgency agency = new TaxAgency();
        agency.setCode("SNAP-CRA-" + suffix);
        agency.setName("Original tax agency " + suffix);
        agency = agencyService.createAgency(agency);

        TaxItem taxItem = new TaxItem();
        taxItem.setCode("GST-SNAPSHOT-" + suffix);
        taxItem.setName("GST snapshot " + suffix);
        taxItem.setRate(new BigDecimal("0.05000"));
        taxItem.setForSales(false);
        taxItem.setForPurchases(true);
        taxItem.setPurchaseReturnLine("PURCHASE-ITC");
        taxItem.setAgency(agency);
        taxItem.setPayableAccount(originalPayable);
        taxItem.setItcAccount(originalItc);
        taxItem = taxCodeService.createItem(taxItem);

        TaxGroup purchaseGroup = new TaxGroup();
        purchaseGroup.setCode("SNAP-GROUP-" + suffix);
        purchaseGroup.setName("Snapshot purchase group " + suffix);
        purchaseGroup.setTaxItems(List.of(taxItem));
        purchaseGroup = taxCodeService.createGroup(purchaseGroup);

        TaxCode taxCode = new TaxCode();
        taxCode.setCode("SNAP-CODE-" + suffix);
        taxCode.setName("Snapshot tax code " + suffix);
        taxCode.setPurchaseTaxGroup(purchaseGroup);
        taxCode = taxCodeService.createCode(taxCode);

        Vendor vendor = vendor(suffix);
        vendor = vendorRepository.save(vendor);
        Bill bill = new Bill();
        bill.setVendor(vendor);
        bill.setBillNumber("SNAP-BILL-" + suffix);
        LocalDate billDate = createTestFiscalYear("Purchase tax snapshot FY " + suffix);
        bill.setBillDate(billDate);
        bill.setDueDate(billDate.plusDays(30));
        bill.setTaxRegime(taxCode.getCode());
        BillLineItem billLine = new BillLineItem();
        billLine.setBill(bill);
        billLine.setExpenseAccount(expenseAccount);
        billLine.setDescription("Tax snapshot fixture");
        billLine.setQuantity(BigDecimal.ONE);
        billLine.setUnitPrice(new BigDecimal("100.00"));
        bill.getLineItems().add(billLine);

        Bill savedBill = billService.createBill(bill, taxCode.getCode());
        Long billId = savedBill.getId();
        Long taxItemId = taxItem.getId();
        assertEquals(new BigDecimal("100.00"), savedBill.getSubtotal());
        assertEquals(new BigDecimal("5.00"), savedBill.getGstAmount());
        assertEquals(new BigDecimal("105.00"), savedBill.getTotalAmount());
        entityManager.flush();
        entityManager.clear();

        assertEquals(1L, entityManager.createQuery(
                "select count(line) from TaxDocumentLine line where line.bill.id = :billId", Long.class)
                .setParameter("billId", billId)
                .getSingleResult());

        TaxAgency revisedAgency = new TaxAgency();
        revisedAgency.setCode("SNAP-RQ-" + suffix);
        revisedAgency.setName("Revised tax agency " + suffix);
        revisedAgency.setActive(true);
        agencyService.updateAgency(agency.getId(), revisedAgency);
        TaxItem revisedItem = new TaxItem();
        revisedItem.setCode(taxItem.getCode());
        revisedItem.setName("Revised GST snapshot " + suffix);
        revisedItem.setRate(new BigDecimal("0.10000"));
        revisedItem.setForSales(false);
        revisedItem.setForPurchases(true);
        revisedItem.setPurchaseReturnLine("PURCHASE-REVISED");
        revisedItem.setActive(true);
        revisedItem.setAgency(agencyService.getById(agency.getId()).orElseThrow());
        revisedItem.setPayableAccount(revisedPayable);
        revisedItem.setItcAccount(revisedItc);
        taxCodeService.updateItem(taxItemId, revisedItem);
        entityManager.flush();
        entityManager.clear();

        Bill reloadedBill = billRepository.findByIdAndCompanyId(
                billId, companyContext.requireCompanyId()).orElseThrow();
        TaxDocumentLine snapshot = reloadedBill.getTaxLines().get(0);

        assertEquals("GST-SNAPSHOT-" + suffix, snapshot.getTaxItemCode());
        assertEquals("GST snapshot " + suffix, snapshot.getTaxItemName());
        assertEquals(new BigDecimal("0.05000"), snapshot.getTaxRate());
        assertEquals("SNAP-CRA-" + suffix, snapshot.getAgencyCode());
        assertEquals("Original tax agency " + suffix, snapshot.getAgencyName());
        assertEquals(originalPayable.getAccountNumber(), snapshot.getPayableAccountNumber());
        assertEquals(originalItc.getAccountNumber(), snapshot.getItcAccountNumber());
        assertEquals(new BigDecimal("100.00"), snapshot.getTaxableBase());
        assertEquals(new BigDecimal("5.00"), snapshot.getTaxAmount());
        assertEquals(new BigDecimal("100.00"), reloadedBill.getSubtotal());
        assertEquals(new BigDecimal("5.00"), reloadedBill.getGstAmount());
        assertEquals(new BigDecimal("105.00"), reloadedBill.getTotalAmount());

        TaxItem currentTaxItem = snapshot.getTaxItem();
        assertEquals(new BigDecimal("0.10000"), currentTaxItem.getRate());
        assertEquals(revisedPayable.getAccountNumber(), currentTaxItem.getPayableAccount().getAccountNumber());
        assertEquals(revisedItc.getAccountNumber(), currentTaxItem.getItcAccount().getAccountNumber());
        assertEquals("SNAP-RQ-" + suffix, currentTaxItem.getAgency().getCode());

        ensureAccount(BillPostingService.AP_ACCOUNT, "Accounts payable", AccountType.LIABILITY);
        Bill received = billService.markBillAsReceived(billId);
        assertEquals(BillStatus.RECEIVED, received.getStatus());

        entityManager.flush();
        entityManager.clear();
        TaxAgency currentAgency = agencyService.getById(agency.getId()).orElseThrow();
        Bill postedBill = billRepository.findByIdAndCompanyId(billId, companyContext.requireCompanyId())
                .orElseThrow();
        assertEquals(new BigDecimal("5.00"),
                taxFilingService.sumItc(currentAgency, billDate, billDate));
        TaxFilingPeriod reportPeriod = new TaxFilingPeriod();
        reportPeriod.setAgency(currentAgency);
        reportPeriod.setPeriodStart(billDate);
        reportPeriod.setPeriodEnd(billDate);
        assertEquals(1, taxFilingService.getReturnLineBreakdown(reportPeriod).stream()
                .filter(row -> "PURCHASE-ITC".equals(row.returnLine())
                        && row.amount().compareTo(new BigDecimal("5.00")) == 0)
                .count());
        GeneralJournal billJournal = journalRepository.findByCompanyIdAndReference(
                companyContext.requireCompanyId(), "BILL-" + billId).orElseThrow();
        assertEquals(JournalStatus.POSTED, billJournal.getStatus());
        assertEquals(1, billJournal.getEntries().stream()
                .filter(entry -> entry.getAccount().getAccountNumber().equals(originalItc.getAccountNumber())
                        && entry.getDebit().compareTo(new BigDecimal("5.00")) == 0)
                .count());
        assertEquals(0, billJournal.getEntries().stream()
                .filter(entry -> entry.getAccount().getAccountNumber().equals(revisedItc.getAccountNumber()))
                .count());
        assertEquals("SNAP-CRA-" + suffix, postedBill.getTaxLines().getFirst().getAgencyCode());
    }

    @Test
    void importedUnlinkedPurchaseTaxSnapshotPostsWithoutClaimingAnUnconfiguredItc() {
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Company company = companyContext.requireCompany();
        ChartOfAccount expenseAccount = account("SNAP-UNLINKED-EXP-" + suffix, AccountType.EXPENSE);
        ensureAccount(BillPostingService.AP_ACCOUNT, "Accounts payable", AccountType.LIABILITY);

        TaxAgency agency = new TaxAgency();
        agency.setCode("SNAP-UNLINKED-AGENCY-" + suffix);
        agency.setName("Imported agency snapshot " + suffix);
        agency = agencyService.createAgency(agency);

        Vendor vendor = vendor(suffix);
        vendor = vendorRepository.save(vendor);
        LocalDate billDate = createTestFiscalYear("Unlinked snapshot FY " + suffix);

        Bill bill = new Bill();
        bill.setCompany(company);
        bill.setVendor(vendor);
        bill.setBillNumber("SNAP-UNLINKED-BILL-" + suffix);
        bill.setBillDate(billDate);
        bill.setDueDate(billDate.plusDays(30));
        bill.setStatus(BillStatus.RECEIVED);
        bill.setSubtotal(new BigDecimal("100.00"));
        bill.setGstAmount(BigDecimal.ZERO);
        bill.setHstAmount(BigDecimal.ZERO);
        bill.setQstAmount(BigDecimal.ZERO);
        bill.setOtherTaxAmount(new BigDecimal("7.00"));
        bill.setTotalAmount(new BigDecimal("107.00"));
        BillLineItem item = new BillLineItem();
        item.setBill(bill);
        item.setExpenseAccount(expenseAccount);
        item.setDescription("Imported unlinked tax snapshot");
        item.setQuantity(BigDecimal.ONE);
        item.setUnitPrice(new BigDecimal("100.00"));
        bill.getLineItems().add(item);

        TaxDocumentLine snapshot = new TaxDocumentLine();
        snapshot.setCompany(company);
        snapshot.setBill(bill);
        snapshot.setTaxItemCode("ENV-" + suffix);
        snapshot.setTaxItemName("Imported environmental purchase tax");
        snapshot.setTaxRate(new BigDecimal("0.07000"));
        snapshot.setAgencyCode(agency.getCode());
        snapshot.setAgencyName(agency.getName());
        snapshot.setSalesTax(false);
        snapshot.setTaxableBase(new BigDecimal("100.00"));
        snapshot.setTaxAmount(new BigDecimal("7.00"));
        snapshot.setItcAccountNumber(null);
        bill.setTaxLines(List.of(snapshot));

        bill = billRepository.save(bill);
        Long billId = bill.getId();
        billPostingService.postBill(bill);
        entityManager.flush();
        entityManager.clear();

        assertEquals(0, BigDecimal.ZERO.compareTo(
                taxFilingService.sumItc(agencyService.getById(agency.getId()).orElseThrow(), billDate, billDate)));
        GeneralJournal journal = journalRepository.findByCompanyIdAndReference(
                companyContext.requireCompanyId(), "BILL-" + billId).orElseThrow();
        assertEquals(JournalStatus.POSTED, journal.getStatus());
        assertEquals(new BigDecimal("107.00"), journal.getEntries().stream()
                .filter(entry -> entry.getAccount().getId().equals(expenseAccount.getId()))
                .map(JournalEntry::getDebit)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        assertEquals(new BigDecimal("107.00"), journal.getEntries().stream()
                .map(JournalEntry::getDebit)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        assertEquals(new BigDecimal("107.00"), journal.getEntries().stream()
                .map(JournalEntry::getCredit)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    @Test
    void issuedInvoiceAndCreditNoteKeepTaxSnapshotsAndPostingAccountsAfterTaxConfigurationChanges() {
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        ChartOfAccount originalPayable = account("SNAP-SALE-PAY-" + suffix, AccountType.LIABILITY);
        ChartOfAccount revisedPayable = account("SNAP-SALE-PAY2-" + suffix, AccountType.LIABILITY);
        ensureAccount(InvoicePostingService.AR_ACCOUNT, "Accounts receivable", AccountType.ASSET);
        ensureAccount(InvoicePostingService.SALES_ACCOUNT, "Sales revenue", AccountType.REVENUE);

        TaxAgency agency = new TaxAgency();
        agency.setCode("SNAP-SALES-CRA-" + suffix);
        agency.setName("Original sales tax agency " + suffix);
        agency = agencyService.createAgency(agency);

        TaxItem taxItem = new TaxItem();
        taxItem.setCode("GST-SALES-SNAPSHOT-" + suffix);
        taxItem.setName("Original sales GST " + suffix);
        taxItem.setRate(new BigDecimal("0.05000"));
        taxItem.setForSales(true);
        taxItem.setForPurchases(false);
        taxItem.setAgency(agency);
        taxItem.setPayableAccount(originalPayable);
        taxItem.setSalesReturnLine("101");
        taxItem = taxCodeService.createItem(taxItem);

        TaxGroup salesGroup = new TaxGroup();
        salesGroup.setCode("SNAP-SALES-GROUP-" + suffix);
        salesGroup.setName("Snapshot sales group " + suffix);
        salesGroup.setTaxItems(List.of(taxItem));
        salesGroup = taxCodeService.createGroup(salesGroup);

        TaxCode taxCode = new TaxCode();
        taxCode.setCode("SNAP-SALES-CODE-" + suffix);
        taxCode.setName("Snapshot sales code " + suffix);
        taxCode.setSalesTaxGroup(salesGroup);
        taxCode = taxCodeService.createCode(taxCode);

        LocalDate invoiceDate = createTestFiscalYear("Snapshot test FY " + suffix);

        Invoice invoice = new Invoice();
        Customer customer = new Customer();
        customer.setCompany(companyContext.requireCompany());
        customer.setName("Sales snapshot customer " + suffix);
        customer.setBusinessName("Sales snapshot customer " + suffix);
        customer.setEmail("sales-snapshot-" + suffix.toLowerCase() + "@example.test");
        customer.setAddress("1 Snapshot Street");
        customer.setCity("Montréal");
        customer.setProvince("QC");
        customer.setPostalCode("H0H 0H0");
        customer.setCountry("Canada");
        customer = customerRepository.save(customer);
        invoice.setCustomer(customer);
        invoice.setInvoiceNumber("SNAP-INVOICE-" + suffix);
        invoice.setInvoiceDate(invoiceDate);
        invoice.setDueDate(invoiceDate.plusDays(30));
        invoice.setTaxRegime(taxCode.getCode());
        invoice.setStatus(InvoiceStatus.DRAFT);
        LineItem invoiceLine = new LineItem();
        invoiceLine.setInvoice(invoice);
        invoiceLine.setDescription("Snapshot sales fixture");
        invoiceLine.setQuantity(BigDecimal.ONE);
        invoiceLine.setUnitPrice(new BigDecimal("100.00"));
        invoice.getLineItems().add(invoiceLine);
        Invoice savedInvoice = invoiceService.createInvoice(invoice, taxCode.getCode());
        Long invoiceId = savedInvoice.getId();
        savedInvoice.setStatus(InvoiceStatus.SENT);
        invoiceRepository.save(savedInvoice);
        invoicePostingService.postInvoice(savedInvoice);
        entityManager.flush();
        entityManager.clear();

        TaxItem revisedItem = new TaxItem();
        revisedItem.setCode(taxItem.getCode());
        revisedItem.setName("Revised sales GST " + suffix);
        revisedItem.setRate(new BigDecimal("0.10000"));
        revisedItem.setForSales(true);
        revisedItem.setForPurchases(false);
        revisedItem.setAgency(agency);
        revisedItem.setPayableAccount(revisedPayable);
        revisedItem.setSalesReturnLine("105");
        revisedItem.setActive(true);
        taxCodeService.updateItem(taxItem.getId(), revisedItem);
        entityManager.flush();
        entityManager.clear();

        Invoice historicalInvoice = invoiceRepository.findByIdAndCompanyId(
                invoiceId, companyContext.requireCompanyId()).orElseThrow();
        TaxDocumentLine invoiceSnapshot = historicalInvoice.getTaxLines().getFirst();
        assertEquals(0, new BigDecimal("105.00")
                .compareTo(invoiceService.getCustomerBalance(historicalInvoice.getCustomer().getId())));
        assertEquals(new BigDecimal("0.05000"), invoiceSnapshot.getTaxRate());
        assertEquals("101", invoiceSnapshot.getSalesReturnLine());
        assertEquals(originalPayable.getAccountNumber(), invoiceSnapshot.getPayableAccountNumber());
        assertEquals(new BigDecimal("5.00"), invoiceSnapshot.getTaxAmount());
        GeneralJournal invoiceJournal = journalRepository.findByCompanyIdAndReference(
                companyContext.requireCompanyId(), "INVOICE-" + invoiceId).orElseThrow();
        assertEquals(1, invoiceJournal.getEntries().stream()
                .filter(entry -> entry.getAccount().getAccountNumber().equals(originalPayable.getAccountNumber()))
                .count());
        assertEquals(0, invoiceJournal.getEntries().stream()
                .filter(entry -> entry.getAccount().getAccountNumber().equals(revisedPayable.getAccountNumber()))
                .count());

        CreditNote draft = creditNoteService.createDraft(invoiceId, "Partial return",
                invoiceDate.plusDays(1), List.of(new CreditNoteService.LineInput(
                        "Returned service", BigDecimal.ONE, new BigDecimal("50.00"))));
        CreditNote issued = creditNoteService.issue(draft.getId());
        Long creditNoteId = issued.getId();
        entityManager.flush();
        entityManager.clear();

        CreditNote historicalCreditNote = creditNoteRepository.findByIdAndCompanyId(
                creditNoteId, companyContext.requireCompanyId()).orElseThrow();
        TaxDocumentLine creditSnapshot = historicalCreditNote.getTaxLines().getFirst();
        assertEquals(new BigDecimal("0.05000"), creditSnapshot.getTaxRate());
        assertEquals("101", creditSnapshot.getSalesReturnLine());
        assertEquals(originalPayable.getAccountNumber(), creditSnapshot.getPayableAccountNumber());
        assertEquals(new BigDecimal("2.50"), creditSnapshot.getTaxAmount());
        assertEquals(0, new BigDecimal("52.50")
                .compareTo(invoiceService.getCustomerBalance(historicalInvoice.getCustomer().getId())));
        GeneralJournal creditJournal = journalRepository.findByCompanyIdAndReference(
                companyContext.requireCompanyId(), "CREDIT-NOTE-" + creditNoteId).orElseThrow();
        assertEquals(1, creditJournal.getEntries().stream()
                .filter(entry -> entry.getAccount().getAccountNumber().equals(originalPayable.getAccountNumber())
                        && entry.getDebit().compareTo(new BigDecimal("2.50")) == 0)
                .count());
        assertEquals(0, creditJournal.getEntries().stream()
                .filter(entry -> entry.getAccount().getAccountNumber().equals(revisedPayable.getAccountNumber()))
                .count());
    }

    private ChartOfAccount account(String number, AccountType type) {
        ChartOfAccount account = new ChartOfAccount();
        account.setAccountNumber(number);
        account.setAccountName(number);
        account.setAccountType(type);
        account.setDescription("Tax snapshot persistence fixture");
        return accountService.createAccount(account);
    }

    private ChartOfAccount ensureAccount(String number, String name, AccountType type) {
        return accountRepository.findByCompanyIdAndAccountNumber(companyContext.requireCompanyId(), number)
                .orElseGet(() -> {
                    ChartOfAccount account = new ChartOfAccount();
                    account.setAccountNumber(number);
                    account.setAccountName(name);
                    account.setAccountType(type);
                    account.setDescription("Tax snapshot posting fixture");
                    return accountService.createAccount(account);
                });
    }

    private Vendor vendor(String suffix) {
        Vendor vendor = new Vendor();
        vendor.setCompany(companyContext.requireCompany());
        vendor.setName("Snapshot Vendor " + suffix);
        vendor.setEmail("snapshot-" + suffix.toLowerCase() + "@example.test");
        vendor.setBusinessName("Snapshot Vendor Ltd. " + suffix);
        vendor.setAddress("1 Snapshot Street");
        vendor.setCity("Montréal");
        vendor.setProvince("QC");
        vendor.setPostalCode("H0H 0H0");
        vendor.setCountry("Canada");
        return vendor;
    }

    private LocalDate createTestFiscalYear(String label) {
        int nextYear = fiscalYearService.getAll().stream()
                .map(FiscalYear::getEndDate)
                .mapToInt(LocalDate::getYear)
                .max()
                .orElse(2096) + 1;
        if (nextYear > 9998) {
            throw new IllegalStateException("No non-overlapping test fiscal year is available");
        }
        LocalDate start = LocalDate.of(nextYear, 1, 1);
        FiscalYear year = new FiscalYear();
        year.setLabel(label);
        year.setStartDate(start);
        year.setEndDate(LocalDate.of(nextYear, 12, 31));
        year.setStatus(FiscalYearStatus.OPEN);
        fiscalYearService.createFiscalYear(year);
        return start;
    }
}
