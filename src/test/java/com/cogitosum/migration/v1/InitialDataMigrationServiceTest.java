package com.cogitosum.migration.v1;

import com.cogitosum.repository.BillRepository;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.CustomerRepository;
import com.cogitosum.repository.CreditNoteRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import com.cogitosum.repository.GeneralLedgerRepository;
import com.cogitosum.repository.InvoiceRepository;
import com.cogitosum.repository.JournalEntryRepository;
import com.cogitosum.repository.BillPaymentRepository;
import com.cogitosum.repository.PaymentRepository;
import com.cogitosum.repository.TaxAgencyRepository;
import com.cogitosum.repository.TaxCodeRepository;
import com.cogitosum.repository.TaxGroupRepository;
import com.cogitosum.repository.TaxItemRepository;
import com.cogitosum.repository.VendorRepository;
import com.cogitosum.entity.Bill;
import com.cogitosum.entity.BillLineItem;
import com.cogitosum.entity.BillPayment;
import com.cogitosum.entity.Company;
import com.cogitosum.entity.CreditNote;
import com.cogitosum.entity.CreditNoteLineItem;
import com.cogitosum.entity.CreditNoteStatus;
import com.cogitosum.entity.Invoice;
import com.cogitosum.entity.Payment;
import com.cogitosum.entity.TaxAgency;
import com.cogitosum.entity.TaxCode;
import com.cogitosum.entity.TaxDocumentLine;
import com.cogitosum.entity.TaxGroup;
import com.cogitosum.entity.TaxItem;
import com.cogitosum.entity.LineItem;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.service.CurrentCompanyContext;
import com.cogitosum.migration.v1.EncryptedMigrationPreviewStore;
import com.cogitosum.web.DatabaseMigrationWebController;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.MessageSource;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.time.Instant;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InitialDataMigrationServiceTest {

    @Mock
    private ChartOfAccountRepository accountRepository;
    @Mock
    private CustomerRepository customerRepository;
    @Mock
    private VendorRepository vendorRepository;
    @Mock
    private InvoiceRepository invoiceRepository;
    @Mock
    private BillRepository billRepository;
    @Mock
    private GeneralJournalRepository journalRepository;
    @Mock
    private JournalEntryRepository journalEntryRepository;
    @Mock
    private GeneralLedgerRepository ledgerRepository;
    @Mock
    private TaxAgencyRepository taxAgencyRepository;
    @Mock
    private TaxItemRepository taxItemRepository;
    @Mock
    private TaxGroupRepository taxGroupRepository;
    @Mock
    private TaxCodeRepository taxCodeRepository;
    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private BillPaymentRepository billPaymentRepository;
    @Mock
    private CreditNoteRepository creditNoteRepository;
    @Mock
    private EntityManager entityManager;
    @Mock
    private CurrentCompanyContext companyContext;
    @Mock
    private EncryptedMigrationPreviewStore previewStore;

    private ObjectMapper objectMapper;
    private InitialDataMigrationService migrationService;
    private final Map<String, TestPendingPreview> pendingPreviews = new java.util.HashMap<>();

    @BeforeEach
    void setUp() throws Exception {
        objectMapper = new ObjectMapper();

        org.mockito.Mockito.lenient().when(previewStore.isEncryptionConfigured()).thenReturn(true);
        org.mockito.Mockito.lenient().when(previewStore.removeExpiredAndCountActive(org.mockito.ArgumentMatchers.any(Instant.class)))
                .thenReturn(0);
        org.mockito.Mockito.lenient().doAnswer(invocation -> {
            pendingPreviews.put(invocation.getArgument(0),
                    new TestPendingPreview(invocation.getArgument(1), invocation.getArgument(2),
                            invocation.getArgument(4)));
            return null;
        }).when(previewStore).save(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.any(Instant.class), org.mockito.ArgumentMatchers.any(byte[].class));
        org.mockito.Mockito.lenient().when(previewStore.consume(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.any(Instant.class))).thenAnswer(invocation -> {
            String token = invocation.getArgument(0);
            TestPendingPreview pending = pendingPreviews.get(token);
            if (pending == null || !pending.requestedBy.equals(invocation.getArgument(1))) {
                throw new IllegalArgumentException("The migration preview is unavailable.");
            }
            if (pending.companyId != invocation.<Long>getArgument(2)) {
                throw new IllegalStateException("The selected company changed after validation.");
            }
            pendingPreviews.remove(token);
            return pending.packageBytes;
        });

        migrationService = new InitialDataMigrationService(objectMapper, accountRepository, customerRepository,
            vendorRepository, invoiceRepository, billRepository, journalRepository, journalEntryRepository,
            ledgerRepository, taxAgencyRepository, taxItemRepository, taxGroupRepository, taxCodeRepository,
            paymentRepository, billPaymentRepository, creditNoteRepository, entityManager, companyContext,
            previewStore);
    }

    @Test
    void previewThenConfirmedImportUsesMappedJpaEntities() throws Exception {
        stubValidImport();
        MigrationPreview preview = migrationService.preview(validPackage(), "admin@example.test");

        assertTrue(preview.isValid());
        assertEquals(2, preview.getRowCounts().get("accounts.csv"));
        assertEquals(2, preview.getRowCounts().get("invoice_lines.csv"));
        assertEquals(2, preview.getRowCounts().get("bill_lines.csv"));
        assertEquals(2, preview.getRowCounts().get("journal_lines.csv"));

        MigrationImportSummary summary =
            migrationService.confirmAndImport(preview.getConfirmationToken(), "admin@example.test");

        assertEquals(13, summary.totalRows());
        verify(accountRepository, org.mockito.Mockito.times(2)).save(any());
        verify(customerRepository).save(any());
        verify(vendorRepository).save(any());
        ArgumentCaptor<Invoice> invoiceCaptor = ArgumentCaptor.forClass(Invoice.class);
        verify(invoiceRepository).save(invoiceCaptor.capture());
        Invoice importedInvoice = invoiceCaptor.getValue();
        assertEquals(new java.math.BigDecimal("25.00"), importedInvoice.getOpeningPaidAmount());
        assertEquals("ON", importedInvoice.getTaxRegime());
        assertEquals(List.of("First consulting", "Second consulting"),
            importedInvoice.getLineItems().stream().map(LineItem::getDescription).toList());
        ArgumentCaptor<Bill> billCaptor = ArgumentCaptor.forClass(Bill.class);
        verify(billRepository).save(billCaptor.capture());
        assertEquals(List.of("First supplies", "Second supplies"),
            billCaptor.getValue().getLineItems().stream().map(BillLineItem::getDescription).toList());
        verify(journalRepository).save(any());
        verify(ledgerRepository, org.mockito.Mockito.times(2)).save(any());
        verify(ledgerRepository).saveAll(any());
        verify(entityManager).flush();
    }

    @Test
    void downloadableExampleZipPassesTheCurrentV1Validator() throws Exception {
        stubMigrationDomainEmpty();
        DatabaseMigrationWebController controller = new DatabaseMigrationWebController(
            migrationService, org.mockito.Mockito.mock(MessageSource.class));
        UsernamePasswordAuthenticationToken administrator = new UsernamePasswordAuthenticationToken(
            "admin@example.test", "", List.of(new SimpleGrantedAuthority("ROLE_ADMIN"),
                new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")));

        var response = controller.downloadExamplePackage(administrator);

        assertEquals(MediaType.parseMediaType("application/zip"), response.getHeaders().getContentType());
        assertTrue(response.getHeaders().getFirst("Content-Disposition")
            .contains("initial-data-migration-v1-example.zip"));
        MigrationPreview preview = migrationService.preview(response.getBody(), administrator.getName());
        assertTrue(preview.isValid(), preview.getErrors().toString());
        assertEquals(5, preview.getRowCounts().get("accounts.csv"));
        assertEquals(5, preview.getRowCounts().get("customers.csv"));
        assertEquals(5, preview.getRowCounts().get("vendors.csv"));
        assertEquals(5, preview.getRowCounts().get("invoices.csv"));
        assertEquals(5, preview.getRowCounts().get("invoice_lines.csv"));
        assertEquals(5, preview.getRowCounts().get("bills.csv"));
        assertEquals(5, preview.getRowCounts().get("bill_lines.csv"));
        assertEquals(5, preview.getRowCounts().get("journal_entries.csv"));
        assertEquals(10, preview.getRowCounts().get("journal_lines.csv"));
    }

    @Test
    void downloadableVersionTwoExampleImportsAccountsTaxesAndPayments() throws Exception {
        stubV2Import();
        DatabaseMigrationWebController controller = new DatabaseMigrationWebController(
            migrationService, org.mockito.Mockito.mock(MessageSource.class));
        UsernamePasswordAuthenticationToken administrator = new UsernamePasswordAuthenticationToken(
            "admin@example.test", "", List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")));

        var response = controller.downloadCurrentExamplePackage(administrator);

        assertEquals(MediaType.parseMediaType("application/zip"), response.getHeaders().getContentType());
        assertTrue(response.getHeaders().getFirst("Content-Disposition")
            .contains("initial-data-migration-v2-example.zip"));
        MigrationPreview preview = migrationService.preview(response.getBody(), administrator.getName());
        assertTrue(preview.isValid(), preview.getErrors().toString());
        assertEquals(8, preview.getRowCounts().get("accounts.csv"));
        assertEquals(1, preview.getRowCounts().get("tax_items.csv"));
        assertEquals(1, preview.getRowCounts().get("payments.csv"));
        assertEquals(1, preview.getRowCounts().get("bill_payments.csv"));

        MigrationImportSummary summary =
            migrationService.confirmAndImport(preview.getConfirmationToken(), administrator.getName());

        assertEquals(35, summary.totalRows());
        ArgumentCaptor<ChartOfAccount> accountCaptor = ArgumentCaptor.forClass(ChartOfAccount.class);
        verify(accountRepository, org.mockito.Mockito.times(9)).save(accountCaptor.capture());
        ChartOfAccount childAccount = accountCaptor.getAllValues().stream()
            .filter(account -> "5010".equals(account.getAccountNumber())).findFirst().orElseThrow();
        assertEquals("5000", childAccount.getParentAccount().getAccountNumber());
        assertEquals(com.cogitosum.entity.AccountCategory.EXPENSE, childAccount.getCategory());

        ArgumentCaptor<TaxGroup> groupCaptor = ArgumentCaptor.forClass(TaxGroup.class);
        verify(taxGroupRepository, org.mockito.Mockito.times(2)).save(groupCaptor.capture());
        assertEquals(1, groupCaptor.getAllValues().getLast().getTaxItems().size());

        ArgumentCaptor<TaxCode> taxCodeCaptor = ArgumentCaptor.forClass(TaxCode.class);
        verify(taxCodeRepository).save(taxCodeCaptor.capture());
        assertEquals("GST", taxCodeCaptor.getValue().getSalesTaxGroup().getCode());
        assertEquals("GST", taxCodeCaptor.getValue().getPurchaseTaxGroup().getCode());

        ArgumentCaptor<Invoice> invoiceCaptor = ArgumentCaptor.forClass(Invoice.class);
        verify(invoiceRepository, org.mockito.Mockito.times(2)).save(invoiceCaptor.capture());
        assertEquals(new java.math.BigDecimal("105.00"), invoiceCaptor.getAllValues().getLast().getPaidAmount());
        assertEquals(new java.math.BigDecimal("0.00"),
            invoiceCaptor.getAllValues().getLast().getOpeningPaidAmount());
        verify(paymentRepository).save(org.mockito.ArgumentMatchers.any(Payment.class));

        ArgumentCaptor<Bill> billCaptor = ArgumentCaptor.forClass(Bill.class);
        verify(billRepository, org.mockito.Mockito.times(2)).save(billCaptor.capture());
        assertEquals(new java.math.BigDecimal("20.00"), billCaptor.getAllValues().getLast().getPaidAmount());
        verify(billPaymentRepository).save(org.mockito.ArgumentMatchers.any(BillPayment.class));
        verify(journalRepository, org.mockito.Mockito.times(4)).save(any());
        verify(ledgerRepository).saveAll(any());
        verify(entityManager).flush();
    }

    @Test
    void downloadableVersionThreeExampleImportsCreditNoteWithSourceInvoiceAndLines() throws Exception {
        stubV2Import();
        when(creditNoteRepository.save(ArgumentMatchers.any()))
            .thenAnswer(invocation -> invocation.getArgument(0));
        DatabaseMigrationWebController controller = new DatabaseMigrationWebController(
            migrationService, org.mockito.Mockito.mock(MessageSource.class));
        UsernamePasswordAuthenticationToken administrator = new UsernamePasswordAuthenticationToken(
            "admin@example.test", "", List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")));

        var response = controller.downloadVersionThreeExamplePackage(administrator);

        assertTrue(response.getHeaders().getFirst("Content-Disposition")
            .contains("initial-data-migration-v3-example.zip"));
        MigrationPreview preview = migrationService.preview(response.getBody(), administrator.getName());
        assertTrue(preview.isValid(), preview.getErrors().toString());
        assertEquals(2, preview.getRowCounts().get("invoices.csv"));
        assertEquals(1, preview.getRowCounts().get("credit_notes.csv"));
        assertEquals(1, preview.getRowCounts().get("credit_note_lines.csv"));

        MigrationImportSummary summary =
            migrationService.confirmAndImport(preview.getConfirmationToken(), administrator.getName());

        assertEquals(39, summary.totalRows());
        ArgumentCaptor<CreditNote> creditNoteCaptor = ArgumentCaptor.forClass(CreditNote.class);
        verify(creditNoteRepository).save(creditNoteCaptor.capture());
        CreditNote importedCreditNote = creditNoteCaptor.getValue();
        assertEquals("EX-CN-001", importedCreditNote.getCreditNoteNumber());
        assertEquals("EX-INV-002", importedCreditNote.getInvoice().getInvoiceNumber());
        assertEquals(CreditNoteStatus.ISSUED, importedCreditNote.getStatus());
        assertEquals(new java.math.BigDecimal("50.00"), importedCreditNote.getSubtotal());
        assertEquals(new java.math.BigDecimal("2.50"), importedCreditNote.getGstAmount());
        assertEquals(new java.math.BigDecimal("52.50"), importedCreditNote.getTotalAmount());
        CreditNoteLineItem line = importedCreditNote.getLineItems().getFirst();
        assertEquals("Original service returned", line.getDescription());
        assertEquals(new java.math.BigDecimal("50.00"), line.getTotal());
    }

    @Test
    void versionFourImportsImmutableTaxDocumentLinesWithoutChangingVersionThree() throws Exception {
        stubV2Import();
        when(creditNoteRepository.save(ArgumentMatchers.any()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        MigrationPreview preview = migrationService.preview(downloadableVersionFourPackage(), "admin@example.test");
        assertTrue(preview.isValid(), preview.getErrors().toString());
        assertEquals(4, preview.getRowCounts().get("tax_document_lines.csv"));

        migrationService.confirmAndImport(preview.getConfirmationToken(), "admin@example.test");

        ArgumentCaptor<TaxDocumentLine> taxLineCaptor = ArgumentCaptor.forClass(TaxDocumentLine.class);
        org.mockito.Mockito.verify(entityManager, org.mockito.Mockito.times(4)).persist(taxLineCaptor.capture());
        assertEquals(List.of("INVOICE", "INVOICE", "BILL", "CREDIT_NOTE"), taxLineCaptor.getAllValues().stream()
                .map(line -> line.getInvoice() != null ? "INVOICE"
                        : line.getBill() != null ? "BILL" : "CREDIT_NOTE")
                .toList());
        assertEquals("GST", taxLineCaptor.getAllValues().getFirst().getTaxItemCode());
        assertEquals(new java.math.BigDecimal("5.00"), taxLineCaptor.getAllValues().getFirst().getTaxAmount());
        assertEquals(new java.math.BigDecimal("2.50"), taxLineCaptor.getAllValues().get(1).getTaxAmount());
    }

    @Test
    void versionFourRejectsCreditTaxSnapshotsThatChangeSourceTreatment() throws Exception {
        String sourceLine = "tax-credit-001,CREDIT_NOTE,credit-001,tax-gst,GST,Goods and services tax,"
                + "0.05000,CRA,Canada Revenue Agency,2310,,103,,true,50.00,2.50";
        for (String changedLine : List.of(
                sourceLine.replace("0.05000", "0.06000"),
                sourceLine.replace(",2310,,103,", ",9999,,103,"))) {
            Map<String, String> files = unzip(downloadableVersionFourPackage());
            files.put("tax_document_lines.csv",
                    files.get("tax_document_lines.csv").replace(sourceLine, changedLine));

            MigrationPreview preview = migrationService.preview(zip(files), "admin@example.test");

            assertFalse(preview.isValid());
            assertTrue(preview.getErrors().stream().anyMatch(error ->
                    error.fileName().equals("tax_document_lines.csv")
                            && error.message().contains("match the source invoice")));
        }
    }

    @Test
    void versionThreeRejectsCreditNoteTaxesThatDoNotMatchSourceInvoice() throws Exception {
        Map<String, String> files = unzip(downloadableVersionThreePackage());
        files.put("credit_notes.csv", files.get("credit_notes.csv").replace("50.00,2.50,0.00", "50.00,2.49,0.00"));

        MigrationPreview preview = migrationService.preview(zip(files), "admin@example.test");

        assertFalse(preview.isValid());
        assertTrue(preview.getErrors().stream().anyMatch(error ->
            error.fileName().equals("credit_notes.csv")
                && error.message().contains("prorated from the source invoice")));
    }

    @Test
    void versionTwoRejectsPaymentsThatDoNotMatchPaidInvoiceStatus() throws Exception {
        Map<String, String> files = unzip(downloadableVersionTwoPackage());
        files.put("payments.csv", files.get("payments.csv").replace("105.00,2026-07-31", "104.00,2026-07-31"));

        MigrationPreview preview = migrationService.preview(zip(files), "admin@example.test");

        assertFalse(preview.isValid());
        assertTrue(preview.getErrors().stream().anyMatch(error ->
            error.fileName().equals("invoices.csv") && error.message().contains("PAID document")));
    }

    @Test
    void versionTwoRejectsCyclicAccountHierarchy() throws Exception {
        Map<String, String> files = unzip(downloadableVersionTwoPackage());
        files.put("accounts.csv", files.get("accounts.csv")
            .replace("account-expense,5000,Operating expenses,EXPENSE,Expense parent,true,EXPENSE,",
                "account-expense,5000,Operating expenses,EXPENSE,Expense parent,true,EXPENSE,account-office"));

        MigrationPreview preview = migrationService.preview(zip(files), "admin@example.test");

        assertFalse(preview.isValid());
        assertTrue(preview.getErrors().stream().anyMatch(error ->
            error.fileName().equals("accounts.csv") && error.message().contains("cycle")));
    }

    @Test
    void versionTwoRejectsExistingTaxConfiguration() throws Exception {
        stubMigrationDomainEmpty();
        when(taxAgencyRepository.findAllByCompanyIdOrderByCodeAsc(1L)).thenReturn(List.of(new TaxAgency()));

        MigrationPreview preview =
            migrationService.preview(downloadableVersionTwoPackage(), "admin@example.test");

        assertFalse(preview.isValid());
        assertTrue(preview.getErrors().stream().anyMatch(error -> error.fileName().equals("manifest.json")));
    }

    @Test
    void previewReportsFileAndRowForBrokenSourceReference() throws Exception {
        Map<String, String> files = validFiles();
        files.put("invoices.csv", files.get("invoices.csv").replace("customer-1", "missing-customer"));

        MigrationPreview preview = migrationService.preview(zip(files), "admin@example.test");

        assertFalse(preview.isValid());
        assertTrue(preview.getErrors().stream().anyMatch(error ->
            error.fileName().equals("invoices.csv")
                && error.rowNumber() == 2
                && error.message().contains("customer_source_id")));
    }

    @Test
    void previewRejectsNonemptyMigrationDomain() throws Exception {
        stubSelectedCompany(1L);
        when(accountRepository.findAllByCompanyIdOrderByAccountNumberAsc(1L)).thenReturn(List.of(new ChartOfAccount()));

        MigrationPreview preview = migrationService.preview(validPackage(), "admin@example.test");

        assertFalse(preview.isValid());
        assertTrue(preview.getErrors().stream().anyMatch(error -> error.fileName().equals("manifest.json")));
    }

    @Test
    void confirmationRejectsWhenSelectedCompanyChangesAfterPreview() throws Exception {
        stubMigrationDomainEmpty();
        MigrationPreview preview = migrationService.preview(validPackage(), "admin@example.test");
        Company otherCompany = new Company();
        otherCompany.setId(2L);
        when(companyContext.requireCompany()).thenReturn(otherCompany);

        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
            () -> migrationService.confirmAndImport(preview.getConfirmationToken(), "admin@example.test"));

        verify(accountRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    void previewRejectsPaidInvoiceWhenPaidAmountDoesNotMatchTotal() throws Exception {
        Map<String, String> files = validFiles();
        files.put("invoices.csv", files.get("invoices.csv").replace(",PARTIALLY_PAID,", ",PAID,"));

        MigrationPreview preview = migrationService.preview(zip(files), "admin@example.test");

        assertFalse(preview.isValid());
        assertTrue(preview.getErrors().stream().anyMatch(error ->
            error.fileName().equals("invoices.csv") && error.message().contains("PAID document")));
    }

    @Test
    void versionOneImportRejectsCreditedInvoicesWithoutTheirCreditNotes() throws Exception {
        Map<String, String> files = validFiles();
        files.put("invoices.csv", files.get("invoices.csv")
                .replace(",PARTIALLY_PAID,", ",CREDITED,"));

        MigrationPreview preview = migrationService.preview(zip(files), "admin@example.test");

        assertFalse(preview.isValid());
        assertTrue(preview.getErrors().stream().anyMatch(error ->
                error.fileName().equals("invoices.csv")
                        && error.message().contains("credit notes are excluded")));
    }

    @Test
    void previewRejectsPartiallyPaidBillWithoutPaidAmount() throws Exception {
        Map<String, String> files = validFiles();
        files.put("bills.csv", files.get("bills.csv").replace(",DRAFT,", ",PARTIALLY_PAID,"));

        MigrationPreview preview = migrationService.preview(zip(files), "admin@example.test");

        assertFalse(preview.isValid());
        assertTrue(preview.getErrors().stream().anyMatch(error ->
            error.fileName().equals("bills.csv") && error.message().contains("PARTIALLY_PAID document")));
    }

    @Test
    void previewRejectsActivePaymentsOnAnUnpaidInvoiceStatus() throws Exception {
        Map<String, String> files = validFiles();
        files.put("invoices.csv", files.get("invoices.csv").replace(",PARTIALLY_PAID,", ",SENT,"));

        MigrationPreview preview = migrationService.preview(zip(files), "admin@example.test");

        assertFalse(preview.isValid());
        assertTrue(preview.getErrors().stream().anyMatch(error ->
                error.fileName().equals("invoices.csv")
                        && error.message().contains("cannot have active payments")));
    }

    @Test
    void previewParsesManifestWithRealJsonParser() throws Exception {
        Map<String, String> files = validFiles();
        files.put("manifest.json", "{\"format\":\"cogitosum-accounting-migration\",\"version\":99}");

        MigrationPreview preview = migrationService.preview(zip(files), "admin@example.test");

        assertFalse(preview.isValid());
        assertTrue(preview.getErrors().stream().anyMatch(error -> error.fileName().equals("manifest.json")));
    }

    private void stubValidImport() {
        when(accountRepository.save(ArgumentMatchers.any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(customerRepository.save(ArgumentMatchers.any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(vendorRepository.save(ArgumentMatchers.any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(invoiceRepository.save(ArgumentMatchers.any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(billRepository.save(ArgumentMatchers.any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(journalRepository.save(ArgumentMatchers.any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(ledgerRepository.save(ArgumentMatchers.any())).thenAnswer(invocation -> invocation.getArgument(0));
        stubMigrationDomainEmpty();
    }

    private record TestPendingPreview(String requestedBy, long companyId, byte[] packageBytes) {
    }

    private void stubV2Import() {
        stubValidImport();
        when(taxAgencyRepository.save(ArgumentMatchers.any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(taxItemRepository.save(ArgumentMatchers.any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(taxGroupRepository.save(ArgumentMatchers.any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(taxCodeRepository.save(ArgumentMatchers.any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(paymentRepository.save(ArgumentMatchers.any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(billPaymentRepository.save(ArgumentMatchers.any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(taxAgencyRepository.findAllByCompanyIdOrderByCodeAsc(1L)).thenReturn(List.of());
        when(taxItemRepository.findAllByCompanyIdOrderByCodeAsc(1L)).thenReturn(List.of());
        when(taxGroupRepository.findAllByCompanyIdOrderByCodeAsc(1L)).thenReturn(List.of());
        when(taxCodeRepository.findAllByCompanyIdOrderByCodeAsc(1L)).thenReturn(List.of());
    }

    private void stubMigrationDomainEmpty() {
        when(accountRepository.findAllByCompanyIdOrderByAccountNumberAsc(1L)).thenReturn(List.of());
        when(customerRepository.findAllByCompanyIdOrderByBusinessNameAsc(1L)).thenReturn(List.of());
        when(vendorRepository.findAllByCompanyIdOrderByBusinessNameAsc(1L)).thenReturn(List.of());
        when(invoiceRepository.findAllByCompanyIdOrderByInvoiceNumberDesc(1L)).thenReturn(List.of());
        when(billRepository.findAllByCompanyIdOrderByBillNumberDesc(1L)).thenReturn(List.of());
        when(journalRepository.findAllByCompanyId(1L)).thenReturn(List.of());
        when(ledgerRepository.findAllByCompanyIdOrderByAccountAccountNumberAsc(1L)).thenReturn(List.of());
        stubSelectedCompany(1L);
    }

    private void stubSelectedCompany(Long companyId) {
        Company company = new Company();
        company.setId(companyId);
        when(companyContext.requireCompany()).thenReturn(company);
    }

    private byte[] validPackage() throws IOException {
        return zip(validFiles());
    }

    private byte[] downloadableVersionTwoPackage() throws IOException {
        DatabaseMigrationWebController controller = new DatabaseMigrationWebController(
            migrationService, org.mockito.Mockito.mock(MessageSource.class));
        UsernamePasswordAuthenticationToken administrator = new UsernamePasswordAuthenticationToken(
            "admin@example.test", "", List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")));
        return controller.downloadCurrentExamplePackage(administrator).getBody();
    }

    private byte[] downloadableVersionThreePackage() throws IOException {
        DatabaseMigrationWebController controller = new DatabaseMigrationWebController(
            migrationService, org.mockito.Mockito.mock(MessageSource.class));
        UsernamePasswordAuthenticationToken administrator = new UsernamePasswordAuthenticationToken(
            "admin@example.test", "", List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")));
        return controller.downloadVersionThreeExamplePackage(administrator).getBody();
    }

    private byte[] downloadableVersionFourPackage() throws IOException {
        DatabaseMigrationWebController controller = new DatabaseMigrationWebController(
                migrationService, org.mockito.Mockito.mock(MessageSource.class));
        UsernamePasswordAuthenticationToken administrator = new UsernamePasswordAuthenticationToken(
                "admin@example.test", "", List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")));
        return controller.downloadVersionFourExamplePackage(administrator).getBody();
    }

    private Map<String, String> unzip(byte[] packageBytes) throws IOException {
        Map<String, String> files = new LinkedHashMap<>();
        try (ZipInputStream input = new ZipInputStream(new ByteArrayInputStream(packageBytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                files.put(entry.getName(), new String(input.readAllBytes(), StandardCharsets.UTF_8));
                input.closeEntry();
            }
        }
        return files;
    }

    private Map<String, String> validFiles() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("manifest.json", "{\"format\":\"cogitosum-accounting-migration\",\"version\":1}");
        files.put("accounts.csv", """
            source_id,account_number,account_name,account_type,description,is_active
            account-cash,1000,Cash,ASSET,Cash account,true
            account-expense,5000,Office expense,EXPENSE,Office expense,true
            """);
        files.put("customers.csv", """
            source_id,name,email,business_name,address,city,province,postal_code,country,business_number,gst_number
            customer-1,Customer One,customer@example.test,Customer One Inc,1 Main Street,Toronto,ON,M1M 1M1,Canada,,
            """);
        files.put("vendors.csv", """
            source_id,name,email,business_name,address,city,province,postal_code,country,business_number,gst_number,qst_number
            vendor-1,Vendor One,vendor@example.test,Vendor One Inc,2 Main Street,Toronto,ON,M2M 2M2,Canada,,,
            """);
        files.put("invoices.csv", """
            source_id,invoice_number,customer_source_id,invoice_date,due_date,status,subtotal,gst_amount,hst_amount,qst_amount,total_amount,paid_amount,tax_regime,notes
            invoice-1,INV-1,customer-1,2026-01-01,2026-01-31,PARTIALLY_PAID,100.00,0.00,0.00,0.00,100.00,25.00,ON,
            """);
        files.put("invoice_lines.csv", """
            source_id,invoice_source_id,line_number,description,quantity,unit_price,total
            invoice-line-2,invoice-1,2,Second consulting,1.00,60.00,60.00
            invoice-line-1,invoice-1,1,First consulting,1.00,40.00,40.00
            """);
        files.put("bills.csv", """
            source_id,bill_number,vendor_source_id,bill_date,due_date,status,subtotal,gst_amount,hst_amount,qst_amount,total_amount,paid_amount,notes
            bill-1,BILL-1,vendor-1,2026-01-02,2026-02-01,DRAFT,100.00,0.00,0.00,0.00,100.00,0.00,
            """);
        files.put("bill_lines.csv", """
            source_id,bill_source_id,line_number,expense_account_source_id,description,quantity,unit_price,total
            bill-line-2,bill-1,2,account-expense,Second supplies,1.00,60.00,60.00
            bill-line-1,bill-1,1,account-expense,First supplies,1.00,40.00,40.00
            """);
        files.put("journal_entries.csv", """
            source_id,journal_number,journal_date,narrative,reference,status,posted_date,posted_by
            journal-1,JRN-1,2026-01-01,Opening entry,,POSTED,2026-01-01T09:00:00,admin
            """);
        files.put("journal_lines.csv", """
            source_id,journal_source_id,line_number,account_source_id,debit,credit,cleared,description
            journal-line-1,journal-1,1,account-cash,100.00,0.00,false,Opening debit
            journal-line-2,journal-1,2,account-expense,0.00,100.00,false,Opening credit
            """);
        return files;
    }

    private byte[] zip(Map<String, String> files) throws IOException {
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String> entry : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            zip.finish();
            return bytes.toByteArray();
        }
    }
}
