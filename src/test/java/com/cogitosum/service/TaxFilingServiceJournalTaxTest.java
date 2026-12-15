package com.cogitosum.service;

import com.cogitosum.entity.AccountType;
import com.cogitosum.entity.AccountCategory;
import com.cogitosum.entity.Bill;
import com.cogitosum.entity.BillStatus;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.Company;
import com.cogitosum.entity.ChequeExpense;
import com.cogitosum.entity.CreditCardCharge;
import com.cogitosum.entity.CreditCardChargeStatus;
import com.cogitosum.entity.CreditNote;
import com.cogitosum.entity.CreditNoteStatus;
import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.JournalEntry;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.entity.Invoice;
import com.cogitosum.entity.InvoiceStatus;
import com.cogitosum.entity.TaxCode;
import com.cogitosum.entity.TaxAgency;
import com.cogitosum.entity.TaxFilingPeriod;
import com.cogitosum.entity.TaxFilingSettlement;
import com.cogitosum.entity.TaxFilingSettlementType;
import com.cogitosum.entity.TaxDocumentLine;
import com.cogitosum.entity.TaxGroup;
import com.cogitosum.entity.TaxItem;
import com.cogitosum.entity.Vendor;
import com.cogitosum.entity.WrittenCheque;
import com.cogitosum.entity.WrittenChequeStatus;
import com.cogitosum.dto.TaxReturnLineDTO;
import com.cogitosum.dto.TaxReturnLineDetailDTO;
import com.cogitosum.dto.TaxReturnRowDTO;
import com.cogitosum.repository.BillRepository;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.CreditCardChargeRepository;
import com.cogitosum.repository.CreditNoteRepository;
import com.cogitosum.repository.InvoiceRepository;
import com.cogitosum.repository.SupplierCreditNoteRepository;
import com.cogitosum.repository.TaxFilingPeriodRepository;
import com.cogitosum.repository.TaxFilingSettlementRepository;
import com.cogitosum.repository.WrittenChequeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TaxFilingServiceJournalTaxTest {

    private TaxFilingService service;
    private GeneralJournalService journalService;
    private TaxAgency agency;
    private TaxItem purchaseItem;
    private ChartOfAccount itcAccount;
    private InvoiceRepository invoiceRepository;
    private BillRepository billRepository;
    private CreditNoteRepository creditNoteRepository;
    private CreditCardChargeRepository creditCardChargeRepository;
    private WrittenChequeRepository chequeRepository;
    private ChartOfAccountRepository accountRepository;
    private TaxFilingPeriodRepository periodRepository;
    private TaxFilingSettlementRepository settlementRepository;
    private TaxCodeService taxCodeService;
    private LocalDate start;
    private LocalDate end;

    @BeforeEach
    void setUp() {
        service = new TaxFilingService();
        journalService = mock(GeneralJournalService.class);
        ReflectionTestUtils.setField(service, "journalService", journalService);
        ReflectionTestUtils.setField(service, "companyContext", mockCompanyContext());
        periodRepository = mock(TaxFilingPeriodRepository.class);
        ReflectionTestUtils.setField(service, "periodRepository", periodRepository);
        settlementRepository = mock(TaxFilingSettlementRepository.class);
        when(settlementRepository.findByCompanyIdAndPeriodIdOrderBySettlementDateAscIdAsc(any(), any()))
                .thenReturn(List.of());
        ReflectionTestUtils.setField(service, "settlementRepository", settlementRepository);

        billRepository = mock(BillRepository.class);
        when(billRepository.findByCompanyIdAndBillDateBetweenOrderByBillDateDesc(eq(1L), any(), any()))
                .thenReturn(List.of());
        ReflectionTestUtils.setField(service, "billRepository", billRepository);

        creditCardChargeRepository = mock(CreditCardChargeRepository.class);
        when(creditCardChargeRepository.findByCompanyIdAndChargeDateBetweenOrderByChargeDateDescIdDesc(
                eq(1L), any(), any())).thenReturn(List.of());
        ReflectionTestUtils.setField(service, "creditCardChargeRepository", creditCardChargeRepository);
        chequeRepository = mock(WrittenChequeRepository.class);
        when(chequeRepository.findByCompanyIdAndChequeDateBetweenOrderByChequeDateDescIdDesc(
                eq(1L), any(), any())).thenReturn(List.of());
        ReflectionTestUtils.setField(service, "chequeRepository", chequeRepository);
        BillService billService = mock(BillService.class);
        when(billService.getRegimes()).thenReturn(InvoiceService.REGIMES);
        ReflectionTestUtils.setField(service, "billService", billService);

        invoiceRepository = mock(InvoiceRepository.class);
        when(invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(eq(1L), any(), any()))
                .thenReturn(List.of());
        ReflectionTestUtils.setField(service, "invoiceRepository", invoiceRepository);
        creditNoteRepository = mock(CreditNoteRepository.class);
        ReflectionTestUtils.setField(service, "creditNoteRepository", creditNoteRepository);
        SupplierCreditNoteRepository supplierCreditNoteRepository = mock(SupplierCreditNoteRepository.class);
        when(supplierCreditNoteRepository
                .findByCompanyIdAndStatusAndCreditDateBetweenOrderByCreditDateDescIdDesc(
                        eq(1L), any(), any(), any())).thenReturn(List.of());
        ReflectionTestUtils.setField(service, "supplierCreditNoteRepository", supplierCreditNoteRepository);
        accountRepository = mock(ChartOfAccountRepository.class);
        ReflectionTestUtils.setField(service, "accountRepository", accountRepository);
        taxCodeService = mock(TaxCodeService.class);
        when(taxCodeService.getItemsByAgency(10L)).thenReturn(List.of());
        when(taxCodeService.getAllCodes()).thenReturn(List.of());
        ReflectionTestUtils.setField(service, "taxCodeService", taxCodeService);

        agency = new TaxAgency();
        agency.setId(10L);
        agency.setCode(TaxFilingService.CRA_CODE);

        itcAccount = new ChartOfAccount();
        itcAccount.setId(20L);
        itcAccount.setAccountType(AccountType.ASSET);
        purchaseItem = new TaxItem();
        purchaseItem.setId(30L);
        purchaseItem.setCode("GST-ITC");
        purchaseItem.setRate(new BigDecimal("0.05000"));
        purchaseItem.setForPurchases(true);
        purchaseItem.setForSales(true);
        purchaseItem.setAgency(agency);
        purchaseItem.setItcAccount(itcAccount);

        start = LocalDate.of(2026, 1, 1);
        end = LocalDate.of(2026, 1, 31);
    }

    @Test
    void rejectsInactiveBankAccountForTaxPayment() {
        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setId(45L);
        period.setStatus(com.cogitosum.entity.TaxFilingStatus.FILED);
        period.setNetOwing(new BigDecimal("100.00"));
        period.setAgency(agency);
        when(periodRepository.findByIdAndCompanyId(45L, 1L)).thenReturn(Optional.of(period));
        when(periodRepository.findLockedByIdAndCompanyId(45L, 1L)).thenReturn(Optional.of(period));

        ChartOfAccount bank = new ChartOfAccount();
        bank.setAccountNumber("1000");
        bank.setAccountType(AccountType.ASSET);
        bank.setCategory(AccountCategory.BANK);
        bank.setActive(false);
        when(accountRepository.findByCompanyIdAndAccountNumber(1L, "1000")).thenReturn(Optional.of(bank));

        assertThrows(IllegalArgumentException.class,
                () -> service.recordPayment(45L, "1000", start, "portal"));
        verifyNoInteractions(journalService);
    }

    @Test
    void rejectsZeroBalanceSettlementWithoutPosting() {
        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setId(48L);
        period.setStatus(com.cogitosum.entity.TaxFilingStatus.SETTLED);
        period.setNetOwing(BigDecimal.ZERO);
        when(periodRepository.findLockedByIdAndCompanyId(48L, 1L)).thenReturn(Optional.of(period));

        assertThrows(IllegalStateException.class,
                () -> service.recordSettlement(48L, "1000", start, BigDecimal.ONE, "tax-filer"));

        verifyNoInteractions(journalService);
    }

    @Test
    void rejectsSettlementAboveTheRemainingFilingBalance() {
        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setId(50L);
        period.setStatus(com.cogitosum.entity.TaxFilingStatus.FILED);
        period.setNetOwing(new BigDecimal("20.00"));
        when(periodRepository.findByIdAndCompanyId(50L, 1L)).thenReturn(Optional.of(period));
        when(periodRepository.findLockedByIdAndCompanyId(50L, 1L)).thenReturn(Optional.of(period));

        assertThrows(IllegalArgumentException.class, () -> service.recordSettlement(
                50L, "1000", start, new BigDecimal("20.01"), "tax-filer"));

        verifyNoInteractions(journalService);
    }

    @Test
    void recordsPartialRefundsAndMarksRefundedOnlyWhenTheBalanceIsFullySettled() {
        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setId(49L);
        period.setAgency(agency);
        period.setPeriodStart(start);
        period.setPeriodEnd(end);
        period.setStatus(com.cogitosum.entity.TaxFilingStatus.FILED);
        period.setNetOwing(new BigDecimal("-20.00"));
        when(periodRepository.findByIdAndCompanyId(49L, 1L)).thenReturn(Optional.of(period));
        when(periodRepository.findLockedByIdAndCompanyId(49L, 1L)).thenReturn(Optional.of(period));

        ChartOfAccount bank = new ChartOfAccount();
        bank.setAccountNumber("1000");
        bank.setAccountType(AccountType.ASSET);
        bank.setCategory(AccountCategory.BANK);
        bank.setActive(true);
        ChartOfAccount payable = new ChartOfAccount();
        payable.setAccountNumber("2310");
        payable.setAccountType(AccountType.LIABILITY);
        payable.setActive(true);
        when(accountRepository.findByCompanyIdAndAccountNumber(1L, "1000")).thenReturn(Optional.of(bank));
        when(accountRepository.findByCompanyIdAndAccountNumber(1L, "2310")).thenReturn(Optional.of(payable));

        List<TaxFilingSettlement> savedSettlements = new ArrayList<>();
        when(settlementRepository.findByCompanyIdAndPeriodIdOrderBySettlementDateAscIdAsc(1L, 49L))
                .thenAnswer(invocation -> savedSettlements);
        org.mockito.Mockito.doAnswer(invocation -> {
            savedSettlements.add(invocation.getArgument(0));
            return invocation.getArgument(0);
        }).when(settlementRepository).save(any(TaxFilingSettlement.class));

        AtomicLong journalIds = new AtomicLong(100L);
        org.mockito.Mockito.when(journalService.createJournal(any())).thenAnswer(invocation -> {
            GeneralJournal journal = invocation.getArgument(0);
            journal.setId(journalIds.getAndIncrement());
            return journal;
        });
        org.mockito.Mockito.when(journalService.postJournal(any(), any()))
                .thenAnswer(invocation -> {
                    GeneralJournal posted = new GeneralJournal();
                    posted.setId(invocation.getArgument(0));
                    return posted;
                });

        service.recordSettlement(49L, "1000", start, new BigDecimal("8.00"), " tax-filer ");
        assertEquals(com.cogitosum.entity.TaxFilingStatus.FILED, period.getStatus());
        assertEquals(1, savedSettlements.size());
        assertEquals(TaxFilingSettlementType.REFUND, savedSettlements.getFirst().getType());
        assertEquals("tax-filer", savedSettlements.getFirst().getPostedBy());

        service.recordSettlement(49L, "1000", end, new BigDecimal("12.00"), "tax-filer");
        assertEquals(com.cogitosum.entity.TaxFilingStatus.REFUNDED, period.getStatus());
        assertEquals(2, savedSettlements.size());
        assertEquals(new BigDecimal("12.00"), savedSettlements.getLast().getAmount());

        org.mockito.ArgumentCaptor<GeneralJournal> journalCaptor =
                org.mockito.ArgumentCaptor.forClass(GeneralJournal.class);
        org.mockito.Mockito.verify(journalService, org.mockito.Mockito.times(2))
                .createJournal(journalCaptor.capture());
        List<JournalEntry> refundEntries = journalCaptor.getAllValues().getLast().getEntries();
        assertEquals(new BigDecimal("12.00"), refundEntries.get(0).getCredit());
        assertEquals(new BigDecimal("12.00"), refundEntries.get(1).getDebit());
    }

    @Test
    void includesTaxableJournalPurchaseBaseInItcTotal() {
        when(journalService.getJournalsByDateRange(start, end)).thenReturn(List.of(
                journal(JournalStatus.POSTED, new BigDecimal("100.00"), BigDecimal.ZERO, false)));

        assertEquals(new BigDecimal("5.00"), service.sumItc(agency, start, end));
    }

    @Test
    void usesJournalAmountDirectlyWhenEntryIsOnTheItcAccount() {
        when(journalService.getJournalsByDateRange(start, end)).thenReturn(List.of(
                journal(JournalStatus.POSTED, new BigDecimal("26.73"), BigDecimal.ZERO, true)));

        assertEquals(new BigDecimal("26.73"), service.sumItc(agency, start, end));
    }

    @Test
    void manualJournalTaxUsesTheSavedRateAgencyAccountAndReturnLineAfterTaxSetupChanges() {
        TaxAgency replacementAgency = new TaxAgency();
        replacementAgency.setId(99L);
        purchaseItem.setRate(new BigDecimal("0.13000"));
        purchaseItem.setAgency(replacementAgency);
        purchaseItem.setSalesReturnLine("205");
        ChartOfAccount replacementPayable = new ChartOfAccount();
        replacementPayable.setId(99L);
        purchaseItem.setPayableAccount(replacementPayable);

        GeneralJournal journal = salesTaxJournal("MANUAL-SALES-1", JournalStatus.POSTED, "JL-MANUAL-1");
        journal.getEntries().getFirst().setTaxSalesReturnLineSnapshot("103");
        when(journalService.isDirectlyEntered(journal)).thenReturn(true);
        when(journalService.getJournalsByDateRange(start, end)).thenReturn(List.of(journal));

        TaxFilingPeriod period = taxPeriod();
        List<TaxReturnLineDTO> lines = service.getReturnLineBreakdown(period);

        assertEquals(new BigDecimal("5.00"), findLine(lines, "103").amount());
        List<TaxReturnLineDetailDTO> details = service.getReturnLineDetails(period, "103");
        assertEquals(1, details.size());
        assertEquals("JOURNAL", details.getFirst().sourceType());
        assertEquals(new BigDecimal("5.00"), details.getFirst().amount());
    }

    @Test
    void productionReversalReferenceOffsetsTheOriginalManualJournalTax() {
        GeneralJournal original = salesTaxJournal("MANUAL-SALES-2", JournalStatus.REVERSED, "JL-MANUAL-2");
        GeneralJournal reversal = new GeneralJournal();
        reversal.setJournalNumber("REV-JL-MANUAL-2");
        reversal.setReference("Reversal of JL-MANUAL-2");
        reversal.setJournalDate(start);
        reversal.setStatus(JournalStatus.POSTED);
        JournalEntry reversedLine = salesTaxEntry(reversal, true);
        reversal.setEntries(List.of(reversedLine));
        when(journalService.isDirectlyEntered(original)).thenReturn(true);
        when(journalService.getJournalByNumber("JL-MANUAL-2")).thenReturn(Optional.of(original));
        when(journalService.getJournalsByDateRange(start, end)).thenReturn(List.of(original, reversal));

        List<TaxReturnLineDTO> lines = service.getReturnLineBreakdown(taxPeriod());

        assertEquals(List.of(), lines);
    }

    @Test
    void doesNotClaimItcWithoutAConfiguredAccountForDocumentSnapshotsOrJournalTaxes() {
        Bill bill = new Bill();
        bill.setStatus(BillStatus.RECEIVED);
        TaxDocumentLine snapshot = new TaxDocumentLine();
        snapshot.setAgencyCode(TaxFilingService.CRA_CODE);
        snapshot.setSalesTax(false);
        snapshot.setTaxAmount(new BigDecimal("5.00"));
        snapshot.setItcAccountNumber(null);
        bill.setTaxLines(List.of(snapshot));
        when(billRepository.findByCompanyIdAndBillDateBetweenOrderByBillDateDesc(1L, start, end))
                .thenReturn(List.of(bill));
        purchaseItem.setItcAccount(null);
        when(journalService.getJournalsByDateRange(start, end)).thenReturn(List.of(
                journal(JournalStatus.POSTED, new BigDecimal("100.00"), BigDecimal.ZERO, false)));

        assertEquals(BigDecimal.ZERO, service.sumItc(agency, start, end));
    }

    @Test
    void reversedJournalAndItsPostedReversalNetToZeroInItcTotal() {
        GeneralJournal original = journal(JournalStatus.REVERSED, new BigDecimal("100.00"), BigDecimal.ZERO, false);
        GeneralJournal reversal = journal(JournalStatus.POSTED, BigDecimal.ZERO, new BigDecimal("100.00"), false);
        when(journalService.getJournalsByDateRange(start, end)).thenReturn(List.of(original, reversal));

        assertEquals(new BigDecimal("0.00"), service.sumItc(agency, start, end));
    }

    @Test
    void includesTaxableJournalSalesBaseInCollectedTotal() {
        ChartOfAccount revenue = new ChartOfAccount();
        revenue.setAccountType(AccountType.REVENUE);
        GeneralJournal sale = new GeneralJournal();
        sale.setStatus(JournalStatus.POSTED);
        sale.setJournalDate(start);
        JournalEntry entry = new JournalEntry();
        entry.setJournal(sale);
        entry.setAccount(revenue);
        entry.setCredit(new BigDecimal("200.00"));
        entry.setDebit(BigDecimal.ZERO);
        entry.setTaxItem(purchaseItem);
        sale.setEntries(List.of(entry));
        when(journalService.getJournalsByDateRange(start, end)).thenReturn(List.of(sale));

        assertEquals(new BigDecimal("10.00"), service.sumTaxCollected(agency, start, end));
    }

    @Test
    void subtractsIssuedCreditNoteTaxesFromTheFilingPeriod() {
        CreditNote note = new CreditNote();
        note.setId(15L);
        note.setCreditNoteNumber("CN-015");
        note.setCreditNoteDate(start);
        note.setStatus(CreditNoteStatus.ISSUED);
        note.setGstAmount(new BigDecimal("3.00"));
        note.setHstAmount(new BigDecimal("2.00"));
        note.setQstAmount(BigDecimal.ZERO);
        when(creditNoteRepository
                .findByCompanyIdAndStatusAndCreditNoteDateBetweenOrderByCreditNoteDateDescIdDesc(
                        1L, CreditNoteStatus.ISSUED, start, end))
                .thenReturn(List.of(note));
        when(journalService.getJournalsByDateRange(start, end)).thenReturn(List.of());

        assertEquals(new BigDecimal("-5.00"), service.sumTaxCollected(agency, start, end));
    }

    @Test
    void explainsSalesTaxReturnLineWithItsInvoiceSource() {
        TaxItem salesItem = new TaxItem();
        salesItem.setId(31L);
        salesItem.setCode("GST");
        salesItem.setName("GST 5%");
        salesItem.setRate(new BigDecimal("0.05000"));
        salesItem.setForSales(true);
        salesItem.setSalesReturnLine("103");
        salesItem.setAgency(agency);
        TaxGroup salesGroup = new TaxGroup();
        salesGroup.setTaxItems(List.of(salesItem));
        TaxCode taxCode = new TaxCode();
        taxCode.setCode("FED");
        taxCode.setSalesTaxGroup(salesGroup);
        when(taxCodeService.getItemsByAgency(10L)).thenReturn(List.of(salesItem));
        when(taxCodeService.getAllCodes()).thenReturn(List.of(taxCode));

        Invoice invoice = new Invoice();
        invoice.setId(71L);
        invoice.setInvoiceNumber("INV-71");
        invoice.setInvoiceDate(start);
        invoice.setTaxRegime("FED");
        invoice.setSubtotal(new BigDecimal("100.00"));
        invoice.setGstAmount(new BigDecimal("5.00"));
        invoice.setHstAmount(BigDecimal.ZERO);
        invoice.setQstAmount(BigDecimal.ZERO);
        when(invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                eq(1L), eq(start), eq(end))).thenReturn(List.of(invoice));
        when(journalService.getJournalsByDateRange(start, end)).thenReturn(List.of());

        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setAgency(agency);
        period.setPeriodStart(start);
        period.setPeriodEnd(end);

        List<TaxReturnLineDetailDTO> details = service.getReturnLineDetails(period, "103");

        assertEquals(1, details.size());
        assertEquals("INVOICE", details.get(0).sourceType());
        assertEquals("INV-71", details.get(0).documentNumber());
        assertEquals(new BigDecimal("5.00"), details.get(0).amount());

        List<TaxReturnLineDetailDTO> totalDetails = service.getReturnLineDetails(period, "105");
        assertEquals(new BigDecimal("5.00"), totalDetails.stream()
                .map(TaxReturnLineDetailDTO::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    @Test
    void usesIssuedDocumentTaxSnapshotsForGenericAgencyReports() {
        agency.setCode("PROVINCIAL");
        Invoice invoice = new Invoice();
        invoice.setId(72L);
        invoice.setInvoiceNumber("INV-72");
        invoice.setInvoiceDate(start);
        invoice.setStatus(com.cogitosum.entity.InvoiceStatus.SENT);
        invoice.setSubtotal(new BigDecimal("100.00"));
        TaxDocumentLine snapshot = new TaxDocumentLine();
        snapshot.setTaxItemCode("PST");
        snapshot.setTaxItemName("Provincial sales tax");
        snapshot.setAgencyCode("PROVINCIAL");
        snapshot.setSalesTax(true);
        snapshot.setSalesReturnLine("PST-1");
        snapshot.setTaxAmount(new BigDecimal("7.00"));
        invoice.setTaxLines(List.of(snapshot));
        when(invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                eq(1L), eq(start), eq(end))).thenReturn(List.of(invoice));

        assertEquals(new BigDecimal("7.00"), service.sumTaxCollected(agency, start, end));

        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setAgency(agency);
        period.setPeriodStart(start);
        period.setPeriodEnd(end);
        List<TaxReturnLineDTO> lines = service.getReturnLineBreakdown(period);
        assertEquals(1, lines.size());
        assertEquals("SALES", lines.getFirst().type());
        assertEquals("PST-1", lines.getFirst().returnLine());
        assertEquals(new BigDecimal("7.00"), lines.getFirst().amount());

        List<TaxReturnRowDTO> rows = service.getTaxReturnRows(period, lines);
        assertEquals("tax.detail.configuredReturnLine", rows.getFirst().descriptionKey());
        assertEquals("PST-1", rows.getFirst().line());
        assertEquals(new BigDecimal("7.00"), rows.getFirst().amount());
    }

    @Test
    void excludesDraftInvoicesFromGenericAgencyTaxTotalsAndReturnLines() {
        Invoice invoice = new Invoice();
        invoice.setInvoiceDate(start);
        invoice.setStatus(InvoiceStatus.DRAFT);
        TaxDocumentLine snapshot = new TaxDocumentLine();
        snapshot.setAgencyCode(TaxFilingService.CRA_CODE);
        snapshot.setSalesTax(true);
        snapshot.setSalesReturnLine("103");
        snapshot.setTaxAmount(new BigDecimal("7.00"));
        invoice.setTaxLines(List.of(snapshot));
        when(invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                eq(1L), eq(start), eq(end))).thenReturn(List.of(invoice));

        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setAgency(agency);
        period.setPeriodStart(start);
        period.setPeriodEnd(end);

        assertEquals(BigDecimal.ZERO, service.sumTaxCollected(agency, start, end));
        assertEquals(List.of(), service.getReturnLineBreakdown(period));
        assertEquals(List.of(), service.getReturnLineDetails(period, "103"));
        assertEquals(List.of(), service.getReturnLineDetails(period, "101"));

        agency.setCode("PROVINCIAL");
        snapshot.setAgencyCode("PROVINCIAL");
        snapshot.setSalesReturnLine("PST-1");
        assertEquals(BigDecimal.ZERO, service.sumTaxCollected(agency, start, end));
        assertEquals(List.of(), service.getReturnLineBreakdown(period));
        assertEquals(List.of(), service.getReturnLineDetails(period, "PST-1"));
    }

    @Test
    void filesAndPaysGenericAgencyAgainstConfiguredTaxAccounts() {
        agency.setCode("PROVINCIAL");
        ChartOfAccount sourcePayable = new ChartOfAccount();
        sourcePayable.setId(21L);
        sourcePayable.setAccountNumber("2311");
        sourcePayable.setAccountType(AccountType.LIABILITY);
        sourcePayable.setActive(true);
        ChartOfAccount itcAccount = new ChartOfAccount();
        itcAccount.setId(22L);
        itcAccount.setAccountNumber("1300");
        itcAccount.setAccountType(AccountType.ASSET);
        itcAccount.setActive(true);
        when(accountRepository.findByCompanyIdAndAccountNumber(1L, "2311"))
                .thenReturn(Optional.of(sourcePayable));
        when(accountRepository.findByCompanyIdAndAccountNumber(1L, "1300"))
                .thenReturn(Optional.of(itcAccount));

        Invoice invoice = new Invoice();
        invoice.setId(73L);
        invoice.setInvoiceNumber("INV-73");
        invoice.setInvoiceDate(start);
        invoice.setStatus(InvoiceStatus.SENT);
        invoice.setSubtotal(new BigDecimal("100.00"));
        TaxDocumentLine snapshot = new TaxDocumentLine();
        snapshot.setTaxItemCode("PST");
        snapshot.setAgencyCode("PROVINCIAL");
        snapshot.setPayableAccountNumber("2311");
        snapshot.setSalesTax(true);
        snapshot.setSalesReturnLine("PST-1");
        snapshot.setTaxAmount(new BigDecimal("7.00"));
        invoice.setTaxLines(List.of(snapshot));
        when(invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                eq(1L), eq(start), eq(end))).thenReturn(List.of(invoice));

        Bill bill = new Bill();
        bill.setBillDate(start);
        bill.setStatus(BillStatus.RECEIVED);
        TaxDocumentLine purchaseSnapshot = new TaxDocumentLine();
        purchaseSnapshot.setTaxItemCode("PST");
        purchaseSnapshot.setAgencyCode("PROVINCIAL");
        purchaseSnapshot.setPayableAccountNumber("2311");
        purchaseSnapshot.setItcAccountNumber("1300");
        purchaseSnapshot.setPurchaseReturnLine("PST-1");
        purchaseSnapshot.setSalesTax(false);
        purchaseSnapshot.setTaxAmount(new BigDecimal("2.00"));
        bill.setTaxLines(List.of(purchaseSnapshot));
        when(billRepository.findByCompanyIdAndBillDateBetweenOrderByBillDateDesc(
                eq(1L), eq(start), eq(end))).thenReturn(List.of(bill));

        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setId(46L);
        period.setAgency(agency);
        period.setPeriodStart(start);
        period.setPeriodEnd(end);
        period.setStatus(com.cogitosum.entity.TaxFilingStatus.OPEN);
        when(periodRepository.findByIdAndCompanyId(46L, 1L)).thenReturn(Optional.of(period));
        when(periodRepository.findLockedByIdAndCompanyId(46L, 1L)).thenReturn(Optional.of(period));
        service.calculate(46L);
        assertEquals(new BigDecimal("7.00"), period.getTaxCollected());
        assertEquals(new BigDecimal("2.00"), period.getTaxItc());

        org.mockito.Mockito.when(journalService.createJournal(any())).thenAnswer(invocation -> {
            GeneralJournal journal = invocation.getArgument(0);
            journal.setId(47L);
            return journal;
        });
        GeneralJournal postedJournal = new GeneralJournal();
        postedJournal.setId(47L);
        org.mockito.Mockito.when(journalService.postJournal(47L, "test"))
                .thenReturn(postedJournal);
        ReflectionTestUtils.setField(service, "returnRowSnapshotRepository",
                mock(com.cogitosum.repository.TaxReturnRowSnapshotRepository.class));

        service.file(46L, "test");

        org.mockito.ArgumentCaptor<GeneralJournal> journalCaptor =
                org.mockito.ArgumentCaptor.forClass(GeneralJournal.class);
        org.mockito.Mockito.verify(journalService, org.mockito.Mockito.times(1))
                .createJournal(journalCaptor.capture());
        List<JournalEntry> filingEntries = journalCaptor.getValue().getEntries();
        assertEquals(2, filingEntries.size());
        assertEquals("2311", filingEntries.get(0).getAccount().getAccountNumber());
        assertEquals(new BigDecimal("2.00"), filingEntries.get(0).getDebit());
        assertEquals("1300", filingEntries.get(1).getAccount().getAccountNumber());
        assertEquals(new BigDecimal("2.00"), filingEntries.get(1).getCredit());
        assertEquals(new BigDecimal("7.00"), period.getTaxCollected());
        assertEquals(new BigDecimal("2.00"), period.getTaxItc());
        assertEquals(new BigDecimal("5.00"), period.getNetOwing());

        ChartOfAccount bank = new ChartOfAccount();
        bank.setId(23L);
        bank.setAccountNumber("1000");
        bank.setAccountType(AccountType.ASSET);
        bank.setCategory(AccountCategory.BANK);
        bank.setActive(true);
        when(accountRepository.findByCompanyIdAndAccountNumber(1L, "1000")).thenReturn(Optional.of(bank));
        service.recordPayment(46L, "1000", end, "test");

        org.mockito.ArgumentCaptor<GeneralJournal> paymentCaptor =
                org.mockito.ArgumentCaptor.forClass(GeneralJournal.class);
        org.mockito.Mockito.verify(journalService, org.mockito.Mockito.times(2))
                .createJournal(paymentCaptor.capture());
        List<JournalEntry> paymentEntries = paymentCaptor.getAllValues().getLast().getEntries();
        assertEquals(2, paymentEntries.size());
        assertEquals("2311", paymentEntries.get(0).getAccount().getAccountNumber());
        assertEquals(new BigDecimal("5.00"), paymentEntries.get(0).getDebit());
        assertEquals("1000", paymentEntries.get(1).getAccount().getAccountNumber());
        assertEquals(new BigDecimal("5.00"), paymentEntries.get(1).getCredit());
    }

    @Test
    void includesCardChargeAndChequeTaxInItcReturnLineAndDetails() {
        TaxItem purchaseTaxItem = new TaxItem();
        purchaseTaxItem.setCode("GST");
        purchaseTaxItem.setName("GST 5%");
        purchaseTaxItem.setRate(new BigDecimal("0.05000"));
        purchaseTaxItem.setForPurchases(true);
        purchaseTaxItem.setPurchaseReturnLine("106");
        purchaseTaxItem.setAgency(agency);
        TaxGroup purchaseGroup = new TaxGroup();
        purchaseGroup.setTaxItems(List.of(purchaseTaxItem));
        TaxCode taxCode = new TaxCode();
        taxCode.setCode("FED");
        taxCode.setPurchaseTaxGroup(purchaseGroup);
        when(taxCodeService.getItemsByAgency(10L)).thenReturn(List.of(purchaseTaxItem));
        when(taxCodeService.getAllCodes()).thenReturn(List.of(taxCode));

        CreditCardCharge charge = new CreditCardCharge();
        charge.setChargeDate(start);
        charge.setTaxRegime("FED");
        charge.setNetAmount(new BigDecimal("100.00"));
        charge.setTaxAmount(new BigDecimal("5.00"));
        charge.setStatus(CreditCardChargeStatus.POSTED);
        when(creditCardChargeRepository.findByCompanyIdAndChargeDateBetweenOrderByChargeDateDescIdDesc(
                eq(1L), eq(start), eq(end))).thenReturn(List.of(charge));

        ChequeExpense expense = new ChequeExpense();
        expense.setTax("FED");
        expense.setAmount(new BigDecimal("100.00"));
        WrittenCheque cheque = new WrittenCheque();
        cheque.setChequeNumber("CHK-82");
        cheque.setChequeDate(start);
        cheque.setStatus(WrittenChequeStatus.ISSUED);
        cheque.setExpenses(List.of(expense));
        when(chequeRepository.findByCompanyIdAndChequeDateBetweenOrderByChequeDateDescIdDesc(
                eq(1L), eq(start), eq(end))).thenReturn(List.of(cheque));
        when(journalService.getJournalsByDateRange(start, end)).thenReturn(List.of());

        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setAgency(agency);
        period.setPeriodStart(start);
        period.setPeriodEnd(end);

        assertEquals(List.of(new TaxReturnLineDTO("PURCHASES", "106", new BigDecimal("10.00"))),
                service.getReturnLineBreakdown(period));
        List<TaxReturnLineDetailDTO> details = service.getReturnLineDetails(period, "106");
        assertEquals(List.of("CREDIT_CARD_CHARGE", "CHEQUE"),
                details.stream().map(TaxReturnLineDetailDTO::sourceType).toList());
        assertEquals(new BigDecimal("100.00"), details.get(0).taxableAmount());
        assertEquals(new BigDecimal("0.05000"), details.get(0).rate());
        assertEquals(new BigDecimal("10.00"), details.stream()
                .map(TaxReturnLineDetailDTO::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    @Test
    void groupsInvoiceTaxesByConfiguredSalesReturnLine() {
        TaxItem salesItem = new TaxItem();
        salesItem.setId(31L);
        salesItem.setCode("GST");
        salesItem.setRate(new BigDecimal("0.05000"));
        salesItem.setForSales(true);
        salesItem.setForPurchases(true);
        salesItem.setAgency(agency);
        salesItem.setSalesReturnLine("103");

        TaxGroup salesGroup = new TaxGroup();
        salesGroup.setTaxItems(List.of(salesItem));
        TaxCode taxCode = new TaxCode();
        taxCode.setCode("FED");
        taxCode.setSalesTaxGroup(salesGroup);
        when(taxCodeService.getItemsByAgency(10L)).thenReturn(List.of(salesItem));
        when(taxCodeService.getAllCodes()).thenReturn(List.of(taxCode));

        Invoice invoice = new Invoice();
        invoice.setTaxRegime("FED");
        invoice.setSubtotal(new BigDecimal("100.00"));
        invoice.setGstAmount(new BigDecimal("5.00"));
        invoice.setHstAmount(BigDecimal.ZERO);
        invoice.setQstAmount(BigDecimal.ZERO);
        when(invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                eq(1L), eq(start), eq(end))).thenReturn(List.of(invoice));
        when(journalService.getJournalsByDateRange(start, end)).thenReturn(List.of());

        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setAgency(agency);
        period.setPeriodStart(start);
        period.setPeriodEnd(end);

        assertEquals(List.of(new TaxReturnLineDTO("SALES", "103", new BigDecimal("5.00"))),
                service.getReturnLineBreakdown(period));
    }

    @Test
    void buildsCalculatedReturnRowsFromSalesAndTaxLines() {
        TaxItem salesItem = new TaxItem();
        salesItem.setId(33L);
        salesItem.setCode("GST");
        salesItem.setRate(new BigDecimal("0.05000"));
        salesItem.setForSales(true);
        salesItem.setForPurchases(true);
        salesItem.setAgency(agency);
        salesItem.setSalesReturnLine("103");
        TaxGroup salesGroup = new TaxGroup();
        salesGroup.setTaxItems(List.of(salesItem));
        TaxCode taxCode = new TaxCode();
        taxCode.setCode("FED");
        taxCode.setSalesTaxGroup(salesGroup);
        when(taxCodeService.getItemsByAgency(10L)).thenReturn(List.of(salesItem));
        when(taxCodeService.getAllCodes()).thenReturn(List.of(taxCode));

        Invoice invoice = new Invoice();
        invoice.setTaxRegime("FED");
        invoice.setSubtotal(new BigDecimal("100.00"));
        invoice.setGstAmount(new BigDecimal("5.00"));
        invoice.setHstAmount(BigDecimal.ZERO);
        invoice.setQstAmount(BigDecimal.ZERO);
        when(invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                eq(1L), eq(start), eq(end))).thenReturn(List.of(invoice));
        when(journalService.getJournalsByDateRange(start, end)).thenReturn(List.of());

        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setAgency(agency);
        period.setPeriodStart(start);
        period.setPeriodEnd(end);

        List<TaxReturnLineDTO> breakdown = service.getReturnLineBreakdown(period);
        List<TaxReturnRowDTO> rows = service.getTaxReturnRows(period, breakdown);

        assertEquals(new BigDecimal("100.00"), findRow(rows, "101").amount());
        assertEquals(new BigDecimal("5.00"), findRow(rows, "105").balance());
        assertEquals(BigDecimal.ZERO, findRow(rows, "108").balance());
        assertEquals(new BigDecimal("5.00"), findRow(rows, "116").balance());
        assertEquals(new BigDecimal("5.00"), rows.get(rows.size() - 1).balance());
    }

    @Test
    void includesOtherIncomeJournalEntriesWithoutDoubleCountingInvoiceJournals() {
        Invoice invoice = new Invoice();
        invoice.setSubtotal(new BigDecimal("100.00"));
        when(invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                eq(1L), eq(start), eq(end))).thenReturn(List.of(invoice));

        ChartOfAccount otherIncome = new ChartOfAccount();
        otherIncome.setAccountType(AccountType.REVENUE);
        otherIncome.setCategory(AccountCategory.OTHER_INCOME);
        GeneralJournal manualJournal = revenueJournal("OTHER-INCOME-1", otherIncome, "75.00");

        ChartOfAccount income = new ChartOfAccount();
        income.setAccountType(AccountType.REVENUE);
        income.setCategory(AccountCategory.INCOME);
        GeneralJournal manualSalesJournal = revenueJournal("MANUAL-SALE-1", income, "50.00");

        GeneralJournal invoiceJournal = revenueJournal("INVOICE-123", income, "100.00");
        when(journalService.isDirectlyEntered(manualJournal)).thenReturn(true);
        when(journalService.isDirectlyEntered(manualSalesJournal)).thenReturn(true);
        when(journalService.getJournalsByDateRange(start, end))
                .thenReturn(List.of(manualJournal, manualSalesJournal, invoiceJournal));

        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setAgency(agency);
        period.setPeriodStart(start);
        period.setPeriodEnd(end);

        List<TaxReturnRowDTO> rows = service.getTaxReturnRows(period, List.of());

        assertEquals(new BigDecimal("225.00"), findRow(rows, "101").amount());
    }

    @Test
    void calculatesCombinedSalesTaxAndQstReturnTotals() {
        agency.setCode(TaxFilingService.MRQ2013_CODE);
        Invoice invoice = new Invoice();
        invoice.setSubtotal(new BigDecimal("33475.00"));
        when(invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                eq(1L), eq(start), eq(end))).thenReturn(List.of(invoice));
        when(journalService.getJournalsByDateRange(start, end)).thenReturn(List.of());

        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setAgency(agency);
        period.setPeriodStart(start);
        period.setPeriodEnd(end);
        List<TaxReturnLineDTO> breakdown = List.of(
                new TaxReturnLineDTO("SALES", "103", new BigDecimal("1709.80")),
                new TaxReturnLineDTO("PURCHASES", "106", new BigDecimal("18.00")),
                new TaxReturnLineDTO("SALES", "203", new BigDecimal("3411.06")));

        List<TaxReturnRowDTO> rows = service.getTaxReturnRows(period, breakdown);

        assertEquals(new BigDecimal("33475.00"), findRow(rows, "101").amount());
        assertEquals(new BigDecimal("1691.80"), findRow(rows, "109").balance());
        assertEquals(new BigDecimal("3411.06"), findRow(rows, "213").balance());
        assertEquals(new BigDecimal("5102.86"), rows.get(rows.size() - 1).balance());
    }

    @Test
    void usesAgencyTaxItemsWhenARegimeGroupContainsItemsForAnotherAgency() {
        TaxAgency cra = new TaxAgency();
        cra.setId(11L);
        cra.setCode(TaxFilingService.CRA_CODE);
        TaxItem craItem = new TaxItem();
        craItem.setCode("TPS");
        craItem.setRate(new BigDecimal("0.05000"));
        craItem.setForSales(true);
        craItem.setForPurchases(true);
        craItem.setAgency(cra);
        TaxGroup salesGroup = new TaxGroup();
        salesGroup.setTaxItems(List.of(craItem));
        TaxCode taxCode = new TaxCode();
        taxCode.setCode("QC");
        taxCode.setSalesTaxGroup(salesGroup);

        agency.setCode(TaxFilingService.MRQ2013_CODE);
        TaxItem legacyItem = new TaxItem();
        legacyItem.setCode("S13-TPS");
        legacyItem.setRate(new BigDecimal("0.05000"));
        legacyItem.setForSales(true);
        legacyItem.setForPurchases(true);
        legacyItem.setAgency(agency);
        legacyItem.setSalesReturnLine("103");
        when(taxCodeService.getItemsByAgency(10L)).thenReturn(List.of(legacyItem));
        when(taxCodeService.getAllCodes()).thenReturn(List.of(taxCode));

        Invoice invoice = new Invoice();
        invoice.setTaxRegime("QC");
        invoice.setSubtotal(new BigDecimal("100.00"));
        invoice.setGstAmount(new BigDecimal("5.00"));
        invoice.setHstAmount(BigDecimal.ZERO);
        invoice.setQstAmount(BigDecimal.ZERO);
        when(invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                eq(1L), eq(start), eq(end))).thenReturn(List.of(invoice));
        when(journalService.getJournalsByDateRange(start, end)).thenReturn(List.of());

        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setAgency(agency);
        period.setPeriodStart(start);
        period.setPeriodEnd(end);

        assertEquals(List.of(new TaxReturnLineDTO("SALES", "103", new BigDecimal("5.00"))),
                service.getReturnLineBreakdown(period));
    }

    @Test
    void reportsUnmappedInvoiceTaxesInsteadOfOmittingThem() {
        TaxItem salesItem = new TaxItem();
        salesItem.setId(32L);
        salesItem.setCode("GST");
        salesItem.setRate(new BigDecimal("0.05000"));
        salesItem.setForSales(true);
        salesItem.setForPurchases(true);
        salesItem.setAgency(agency);
        TaxGroup salesGroup = new TaxGroup();
        salesGroup.setTaxItems(List.of(salesItem));
        TaxCode taxCode = new TaxCode();
        taxCode.setCode("FED");
        taxCode.setSalesTaxGroup(salesGroup);
        when(taxCodeService.getItemsByAgency(10L)).thenReturn(List.of(salesItem));
        when(taxCodeService.getAllCodes()).thenReturn(List.of(taxCode));

        Invoice invoice = new Invoice();
        invoice.setTaxRegime("FED");
        invoice.setSubtotal(new BigDecimal("100.00"));
        invoice.setGstAmount(new BigDecimal("5.00"));
        invoice.setHstAmount(BigDecimal.ZERO);
        invoice.setQstAmount(BigDecimal.ZERO);
        when(invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                eq(1L), eq(start), eq(end))).thenReturn(List.of(invoice));
        when(journalService.getJournalsByDateRange(start, end)).thenReturn(List.of());

        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setAgency(agency);
        period.setPeriodStart(start);
        period.setPeriodEnd(end);

        assertEquals(List.of(new TaxReturnLineDTO("SALES", null, new BigDecimal("5.00"))),
                service.getReturnLineBreakdown(period));
        org.junit.jupiter.api.Assertions.assertTrue(service.hasUnmappedReturnLineAmounts(period));
    }

    private TaxReturnRowDTO findRow(List<TaxReturnRowDTO> rows, String line) {
        return rows.stream()
                .filter(row -> java.util.Objects.equals(line, row.line()))
                .findFirst()
                .orElseThrow();
    }

    private GeneralJournal revenueJournal(String reference, ChartOfAccount account, String amount) {
        GeneralJournal journal = new GeneralJournal();
        journal.setReference(reference);
        journal.setStatus(JournalStatus.POSTED);
        journal.setJournalDate(start);
        JournalEntry entry = new JournalEntry();
        entry.setJournal(journal);
        entry.setAccount(account);
        entry.setDebit(BigDecimal.ZERO);
        entry.setCredit(new BigDecimal(amount));
        journal.setEntries(List.of(entry));
        return journal;
    }

    private GeneralJournal journal(JournalStatus status, BigDecimal debit, BigDecimal credit,
                                   boolean onItcAccount) {
        GeneralJournal journal = new GeneralJournal();
        journal.setStatus(status);
        journal.setJournalDate(start);
        JournalEntry entry = new JournalEntry();
        entry.setJournal(journal);
        ChartOfAccount account = onItcAccount ? itcAccount : new ChartOfAccount();
        if (!onItcAccount) {
            account.setAccountType(AccountType.EXPENSE);
        }
        entry.setAccount(account);
        entry.setDebit(debit);
        entry.setCredit(credit);
        entry.setTaxItem(purchaseItem);
        Vendor vendor = new Vendor();
        entry.setVendor(vendor);
        journal.setEntries(List.of(entry));
        return journal;
    }

    private TaxFilingPeriod taxPeriod() {
        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setAgency(agency);
        period.setPeriodStart(start);
        period.setPeriodEnd(end);
        return period;
    }

    private GeneralJournal salesTaxJournal(String reference, JournalStatus status, String journalNumber) {
        GeneralJournal journal = new GeneralJournal();
        journal.setReference(reference);
        journal.setJournalNumber(journalNumber);
        journal.setStatus(status);
        journal.setJournalDate(start);
        journal.setEntries(List.of(salesTaxEntry(journal, false)));
        return journal;
    }

    private JournalEntry salesTaxEntry(GeneralJournal journal, boolean debit) {
        ChartOfAccount revenue = new ChartOfAccount();
        revenue.setId(40L);
        revenue.setAccountType(AccountType.REVENUE);
        JournalEntry entry = new JournalEntry();
        entry.setJournal(journal);
        entry.setAccount(revenue);
        entry.setDebit(debit ? new BigDecimal("100.00") : BigDecimal.ZERO);
        entry.setCredit(debit ? BigDecimal.ZERO : new BigDecimal("100.00"));
        entry.setTaxItem(purchaseItem);
        entry.setTaxRateSnapshot(new BigDecimal("0.05000"));
        entry.setTaxForSalesSnapshot(true);
        entry.setTaxForPurchasesSnapshot(false);
        entry.setTaxSalesReturnLineSnapshot("105");
        entry.setTaxAgencySnapshotId(10L);
        entry.setTaxPayableAccountSnapshotId(50L);
        return entry;
    }

    private TaxReturnLineDTO findLine(List<TaxReturnLineDTO> lines, String line) {
        return lines.stream()
                .filter(row -> line.equals(row.returnLine()))
                .findFirst()
                .orElseThrow();
    }

    private CurrentCompanyContext mockCompanyContext() {
        CurrentCompanyContext context = mock(CurrentCompanyContext.class);
        when(context.requireCompanyId()).thenReturn(1L);
        Company company = new Company();
        company.setId(1L);
        when(context.requireCompany()).thenReturn(company);
        return context;
    }
}
