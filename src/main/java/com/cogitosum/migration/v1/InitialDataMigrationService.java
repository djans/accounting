package com.cogitosum.migration.v1;

import com.cogitosum.entity.AccountType;
import com.cogitosum.entity.AccountCategory;
import com.cogitosum.entity.Bill;
import com.cogitosum.entity.BillLineItem;
import com.cogitosum.entity.BillPayment;
import com.cogitosum.entity.BillStatus;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.Company;
import com.cogitosum.entity.Customer;
import com.cogitosum.entity.CreditNote;
import com.cogitosum.entity.CreditNoteLineItem;
import com.cogitosum.entity.CreditNoteStatus;
import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.GeneralLedger;
import com.cogitosum.entity.Invoice;
import com.cogitosum.entity.InvoiceStatus;
import com.cogitosum.entity.JournalEntry;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.entity.LineItem;
import com.cogitosum.entity.Payment;
import com.cogitosum.entity.PaymentMethod;
import com.cogitosum.entity.PaymentStatus;
import com.cogitosum.entity.TaxAgency;
import com.cogitosum.entity.TaxCode;
import com.cogitosum.entity.TaxDocumentLine;
import com.cogitosum.entity.TaxGroup;
import com.cogitosum.entity.TaxItem;
import com.cogitosum.entity.Vendor;
import com.cogitosum.repository.BillPaymentRepository;
import com.cogitosum.repository.BillRepository;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.CustomerRepository;
import com.cogitosum.repository.CreditNoteRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import com.cogitosum.repository.GeneralLedgerRepository;
import com.cogitosum.repository.InvoiceRepository;
import com.cogitosum.repository.JournalEntryRepository;
import com.cogitosum.repository.PaymentRepository;
import com.cogitosum.repository.TaxAgencyRepository;
import com.cogitosum.repository.TaxCodeRepository;
import com.cogitosum.repository.TaxGroupRepository;
import com.cogitosum.repository.TaxItemRepository;
import com.cogitosum.repository.VendorRepository;
import com.cogitosum.service.CurrentCompanyContext;
import com.cogitosum.service.TaxCalculationService;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.unit.DataSize;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Imports the narrowly defined, versioned initial-data package. It intentionally
 * uses JPA entities and repositories, never the table-oriented backup importer.
 */
@Service
public class InitialDataMigrationService {

    public static final String FORMAT = "cogitosum-accounting-migration";
    public static final int VERSION = 1;
    public static final int VERSION_2 = 2;
    public static final int VERSION_3 = 3;
    public static final int CURRENT_VERSION = 4;

    private long maxUploadBytes = DataSize.ofMegabytes(20).toBytes();
    private static final int MAX_ENTRY_BYTES = 5 * 1024 * 1024;
    private static final int MAX_ZIP_ENTRIES = 20;
    private static final int MAX_ERRORS = 100;
    private static final int MAX_TEXT_CELL_CHARS = 10_000;

    private static final List<String> REQUIRED_FILES_V1 = List.of(
        "manifest.json",
        "accounts.csv",
        "customers.csv",
        "vendors.csv",
        "invoices.csv",
        "invoice_lines.csv",
        "bills.csv",
        "bill_lines.csv",
        "journal_entries.csv",
        "journal_lines.csv"
    );

    private static final List<String> REQUIRED_FILES_V2 = List.of(
        "manifest.json",
        "accounts.csv",
        "customers.csv",
        "vendors.csv",
        "invoices.csv",
        "invoice_lines.csv",
        "bills.csv",
        "bill_lines.csv",
        "journal_entries.csv",
        "journal_lines.csv",
        "tax_agencies.csv",
        "tax_items.csv",
        "tax_groups.csv",
        "tax_group_items.csv",
        "tax_codes.csv",
        "payments.csv",
        "bill_payments.csv"
    );

    private static final List<String> REQUIRED_FILES_V3 = List.of(
        "manifest.json",
        "accounts.csv",
        "customers.csv",
        "vendors.csv",
        "invoices.csv",
        "invoice_lines.csv",
        "bills.csv",
        "bill_lines.csv",
        "journal_entries.csv",
        "journal_lines.csv",
        "tax_agencies.csv",
        "tax_items.csv",
        "tax_groups.csv",
        "tax_group_items.csv",
        "tax_codes.csv",
        "payments.csv",
        "bill_payments.csv",
        "credit_notes.csv",
        "credit_note_lines.csv"
    );

    private static final List<String> REQUIRED_FILES_V4 = append(
            REQUIRED_FILES_V3, "tax_document_lines.csv");

    private static final Set<String> SUPPORTED_FILES = Set.of(
        "manifest.json", "accounts.csv", "customers.csv", "vendors.csv", "invoices.csv",
        "invoice_lines.csv", "bills.csv", "bill_lines.csv", "journal_entries.csv", "journal_lines.csv",
        "tax_agencies.csv", "tax_items.csv", "tax_groups.csv", "tax_group_items.csv", "tax_codes.csv",
        "payments.csv", "bill_payments.csv", "credit_notes.csv", "credit_note_lines.csv",
        "tax_document_lines.csv"
    );

    private static final Map<String, List<String>> HEADERS_V1 = Map.ofEntries(
        Map.entry("accounts.csv", List.of(
            "source_id", "account_number", "account_name", "account_type", "description", "is_active")),
        Map.entry("customers.csv", List.of(
            "source_id", "name", "email", "business_name", "address", "city", "province", "postal_code",
            "country", "business_number", "gst_number")),
        Map.entry("vendors.csv", List.of(
            "source_id", "name", "email", "business_name", "address", "city", "province", "postal_code",
            "country", "business_number", "gst_number", "qst_number")),
        Map.entry("invoices.csv", List.of(
            "source_id", "invoice_number", "customer_source_id", "invoice_date", "due_date", "status",
            "subtotal", "gst_amount", "hst_amount", "qst_amount", "total_amount", "paid_amount",
            "tax_regime", "notes")),
        Map.entry("invoice_lines.csv", List.of(
            "source_id", "invoice_source_id", "line_number", "description", "quantity", "unit_price", "total")),
        Map.entry("bills.csv", List.of(
            "source_id", "bill_number", "vendor_source_id", "bill_date", "due_date", "status",
            "subtotal", "gst_amount", "hst_amount", "qst_amount", "total_amount", "paid_amount", "notes")),
        Map.entry("bill_lines.csv", List.of(
            "source_id", "bill_source_id", "line_number", "expense_account_source_id", "description",
            "quantity", "unit_price", "total")),
        Map.entry("journal_entries.csv", List.of(
            "source_id", "journal_number", "journal_date", "narrative", "reference", "status",
            "posted_date", "posted_by")),
        Map.entry("journal_lines.csv", List.of(
            "source_id", "journal_source_id", "line_number", "account_source_id", "debit", "credit",
            "cleared", "description"))
    );

    private static final Map<String, List<String>> HEADERS_V2 = Map.ofEntries(
        Map.entry("accounts.csv", List.of(
            "source_id", "account_number", "account_name", "account_type", "description", "is_active",
            "category", "parent_account_source_id")),
        Map.entry("customers.csv", HEADERS_V1.get("customers.csv")),
        Map.entry("vendors.csv", HEADERS_V1.get("vendors.csv")),
        Map.entry("invoices.csv", List.of(
            "source_id", "invoice_number", "customer_source_id", "invoice_date", "due_date", "status",
            "subtotal", "gst_amount", "hst_amount", "qst_amount", "total_amount", "opening_paid_amount",
            "tax_regime", "notes")),
        Map.entry("invoice_lines.csv", HEADERS_V1.get("invoice_lines.csv")),
        Map.entry("bills.csv", List.of(
            "source_id", "bill_number", "vendor_source_id", "bill_date", "due_date", "status",
            "subtotal", "gst_amount", "hst_amount", "qst_amount", "total_amount", "opening_paid_amount",
            "tax_regime", "notes")),
        Map.entry("bill_lines.csv", HEADERS_V1.get("bill_lines.csv")),
        Map.entry("journal_entries.csv", HEADERS_V1.get("journal_entries.csv")),
        Map.entry("journal_lines.csv", HEADERS_V1.get("journal_lines.csv")),
        Map.entry("tax_agencies.csv", List.of(
            "source_id", "code", "name", "address", "website", "account_number", "is_active")),
        Map.entry("tax_items.csv", List.of(
            "source_id", "code", "name", "rate", "for_sales", "for_purchases", "sales_return_line",
            "purchase_return_line", "agency_source_id", "payable_account_source_id", "itc_account_source_id",
            "is_active")),
        Map.entry("tax_groups.csv", List.of("source_id", "code", "name", "is_active")),
        Map.entry("tax_group_items.csv", List.of(
            "source_id", "tax_group_source_id", "tax_item_source_id")),
        Map.entry("tax_codes.csv", List.of(
            "source_id", "code", "name", "sales_group_source_id", "purchase_group_source_id", "is_active")),
        Map.entry("payments.csv", List.of(
            "source_id", "invoice_source_id", "bank_account_source_id", "ar_account_source_id", "amount",
            "payment_date", "payment_method", "status", "transaction_id", "notes")),
        Map.entry("bill_payments.csv", List.of(
            "source_id", "bill_source_id", "bank_account_source_id", "amount", "payment_date",
            "payment_method", "status", "transaction_id", "notes"))
    );

    private static final Map<String, List<String>> HEADERS_V3 = withCreditNoteHeaders();
    private static final Map<String, List<String>> HEADERS_V4 = withTaxDocumentLineHeaders();

    private static Map<String, List<String>> withCreditNoteHeaders() {
        Map<String, List<String>> headers = new LinkedHashMap<>(HEADERS_V2);
        headers.put("credit_notes.csv", List.of(
            "source_id", "credit_note_number", "invoice_source_id", "credit_note_date", "status", "reason",
            "subtotal", "gst_amount", "hst_amount", "qst_amount", "total_amount"));
        headers.put("credit_note_lines.csv", List.of(
            "source_id", "credit_note_source_id", "line_number", "description", "quantity", "unit_price", "total"));
        return Map.copyOf(headers);
    }

    private static Map<String, List<String>> withTaxDocumentLineHeaders() {
        Map<String, List<String>> headers = new LinkedHashMap<>(HEADERS_V3);
        headers.put("invoices.csv", append(HEADERS_V3.get("invoices.csv"),
                "other_tax_amount"));
        headers.put("bills.csv", append(HEADERS_V3.get("bills.csv"),
                "other_tax_amount"));
        headers.put("credit_notes.csv", append(HEADERS_V3.get("credit_notes.csv"),
                "other_tax_amount"));
        headers.put("tax_document_lines.csv", List.of(
                "source_id", "document_type", "document_source_id", "tax_item_source_id",
                "tax_item_code", "tax_item_name", "tax_rate", "agency_code", "agency_name",
                "payable_account_number", "itc_account_number", "sales_return_line",
                "purchase_return_line", "sales_tax", "taxable_base", "tax_amount"));
        return Map.copyOf(headers);
    }

    private static List<String> append(List<String> values, String value) {
        List<String> result = new ArrayList<>(values);
        result.add(value);
        return List.copyOf(result);
    }

    private final ObjectMapper objectMapper;
    private final ChartOfAccountRepository accountRepository;
    private final CustomerRepository customerRepository;
    private final VendorRepository vendorRepository;
    private final InvoiceRepository invoiceRepository;
    private final BillRepository billRepository;
    private final GeneralJournalRepository journalRepository;
    private final JournalEntryRepository journalEntryRepository;
    private final GeneralLedgerRepository ledgerRepository;
    private final TaxAgencyRepository taxAgencyRepository;
    private final TaxItemRepository taxItemRepository;
    private final TaxGroupRepository taxGroupRepository;
    private final TaxCodeRepository taxCodeRepository;
    private final PaymentRepository paymentRepository;
    private final BillPaymentRepository billPaymentRepository;
    private final CreditNoteRepository creditNoteRepository;
    private final EntityManager entityManager;
    private final CurrentCompanyContext companyContext;
    private final EncryptedMigrationPreviewStore previewStore;
    private final SecureRandom secureRandom = new SecureRandom();
    private final Object importMonitor = new Object();

    public InitialDataMigrationService(
            ObjectMapper objectMapper,
            ChartOfAccountRepository accountRepository,
            CustomerRepository customerRepository,
            VendorRepository vendorRepository,
            InvoiceRepository invoiceRepository,
            BillRepository billRepository,
            GeneralJournalRepository journalRepository,
            JournalEntryRepository journalEntryRepository,
            GeneralLedgerRepository ledgerRepository,
            TaxAgencyRepository taxAgencyRepository,
            TaxItemRepository taxItemRepository,
            TaxGroupRepository taxGroupRepository,
            TaxCodeRepository taxCodeRepository,
            PaymentRepository paymentRepository,
            BillPaymentRepository billPaymentRepository,
            CreditNoteRepository creditNoteRepository,
            EntityManager entityManager,
            CurrentCompanyContext companyContext,
            EncryptedMigrationPreviewStore previewStore) {
        this.objectMapper = objectMapper;
        this.accountRepository = accountRepository;
        this.customerRepository = customerRepository;
        this.vendorRepository = vendorRepository;
        this.invoiceRepository = invoiceRepository;
        this.billRepository = billRepository;
        this.journalRepository = journalRepository;
        this.journalEntryRepository = journalEntryRepository;
        this.ledgerRepository = ledgerRepository;
        this.taxAgencyRepository = taxAgencyRepository;
        this.taxItemRepository = taxItemRepository;
        this.taxGroupRepository = taxGroupRepository;
        this.taxCodeRepository = taxCodeRepository;
        this.paymentRepository = paymentRepository;
        this.billPaymentRepository = billPaymentRepository;
        this.creditNoteRepository = creditNoteRepository;
        this.entityManager = entityManager;
        this.companyContext = companyContext;
        this.previewStore = previewStore;
    }

    @Value("${app.database.max-upload-size:20MB}")
    public void setMaxUploadSize(DataSize maxUploadSize) {
        this.maxUploadBytes = maxUploadSize.toBytes();
    }

    /**
     * Parses a package and retains an immutable, short-lived plan for a later,
     * separate confirmation request. No database rows are written here.
     */
    public MigrationPreview preview(byte[] packageBytes, String requestedBy) {
        Validation validation = new Validation();
        MigrationPlan plan = parse(packageBytes, validation);
        if (validation.hasErrors()) {
            return new MigrationPreview(null, plan.rowCounts, validation.errors);
        }
        if (!previewStore.isEncryptionConfigured()) {
            validation.error("manifest.json", 0,
                    "Encrypted shared migration previews are unavailable. Configure APP_MIGRATION_PACKAGE_ENCRYPTION_KEY.");
            return new MigrationPreview(null, plan.rowCounts, validation.errors);
        }
        Company company = companyContext.requireCompany();
        if (!isMigrationDomainEmpty(company, plan.version >= VERSION_2)) {
            validation.error("manifest.json", 0,
                "The target already contains accounting data; initial migration is allowed only into an empty migration domain.");
            return new MigrationPreview(null, plan.rowCounts, validation.errors);
        }

        Instant expiresAt = Instant.now().plusSeconds(15 * 60);
        if (previewStore.removeExpiredAndCountActive(Instant.now()) >= EncryptedMigrationPreviewStore.MAX_PENDING_IMPORTS) {
            validation.error("manifest.json", 0, "Too many pending migration previews exist. Try again shortly.");
            return new MigrationPreview(null, plan.rowCounts, validation.errors);
        }

        String token = newToken();
        previewStore.save(token, requestedBy, company.getId(), expiresAt, packageBytes);
        return new MigrationPreview(token, plan.rowCounts, List.of());
    }

    /**
     * Performs the only write path. The transaction, final empty-domain check and
     * JVM import monitor prevent a preview from turning into a partial or merged import.
     */
    @Transactional(isolation = Isolation.SERIALIZABLE)
    public MigrationImportSummary confirmAndImport(String token, String requestedBy) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("The migration preview has expired or is not available. Validate the package again.");
        }
        Company selectedCompany = companyContext.requireCompany();
        byte[] packageBytes = previewStore.consume(token, requestedBy, selectedCompany.getId(), Instant.now());
        Validation validation = new Validation();
        MigrationPlan plan = parse(packageBytes, validation);
        if (validation.hasErrors()) {
            throw new IllegalStateException("The stored migration package no longer passes validation.");
        }

        synchronized (importMonitor) {
            Company company = companyContext.requireCompany();
            if (!Objects.equals(company.getId(), selectedCompany.getId())) {
                throw new IllegalStateException(
                    "The selected company changed after validation. Select the validated company and validate the package again.");
            }
            if (!isMigrationDomainEmpty(company, plan.version >= VERSION_2)) {
                throw new IllegalStateException(
                    "The target now contains accounting data. No migration data was imported.");
            }
            importPlan(plan, company);
            entityManager.flush();
            return new MigrationImportSummary(plan.rowCounts);
        }
    }

    private MigrationPlan parse(byte[] packageBytes, Validation validation) {
        MigrationPlan empty = MigrationPlan.empty();
        if (packageBytes == null || packageBytes.length == 0) {
            validation.error("manifest.json", 0, "Select a non-empty migration package.");
            return empty;
        }
        if (packageBytes.length > maxUploadBytes) {
            validation.error("manifest.json", 0, "The migration package exceeds the configured upload size limit.");
            return empty;
        }

        Map<String, byte[]> entries = readZip(packageBytes, validation);
        if (entries.isEmpty() || validation.hasErrors()) {
            return empty;
        }
        Integer version = validateManifest(entries.get("manifest.json"), validation);
        if (validation.hasErrors() || version == null) {
            return empty;
        }

        List<String> requiredFiles = requiredFiles(version);
        for (String required : requiredFiles) {
            if (!entries.containsKey(required)) {
                validation.error(required, 0, "Required file is missing from the package.");
            }
        }
        if (entries.keySet().stream().anyMatch(name -> !requiredFiles.contains(name))) {
            validation.error("manifest.json", 0, "The package contains files that are not supported by its version.");
        }
        if (validation.hasErrors()) {
            return empty;
        }

        Map<String, List<String>> headers = switch (version) {
            case VERSION -> HEADERS_V1;
            case VERSION_2 -> HEADERS_V2;
            case VERSION_3 -> HEADERS_V3;
            case CURRENT_VERSION -> HEADERS_V4;
            default -> throw new IllegalStateException("Validated migration version is unsupported.");
        };
        Map<String, List<CsvRecord>> csv = new LinkedHashMap<>();
        Map<String, Integer> rowCounts = new LinkedHashMap<>();
        for (String filename : headers.keySet()) {
            List<CsvRecord> rows = parseCanonicalCsv(filename, entries.get(filename), headers.get(filename), validation);
            csv.put(filename, rows);
            rowCounts.put(filename, rows.size());
        }
        if (validation.hasErrors()) {
            return MigrationPlan.withCounts(rowCounts);
        }

        MigrationPlan plan = toPlan(version, csv, rowCounts, validation);
        validateRelationships(plan, validation);
        return plan;
    }

    private Map<String, byte[]> readZip(byte[] packageBytes, Validation validation) {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        int[] totalUncompressed = {0};
        int entryCount = 0;

        try (ZipInputStream input = new ZipInputStream(
                new ByteArrayInputStream(packageBytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                if (++entryCount > MAX_ZIP_ENTRIES) {
                    validation.error("manifest.json", 0, "The package contains too many ZIP entries.");
                    break;
                }
                String name = entry.getName();
                if (entry.isDirectory() || name == null || !SUPPORTED_FILES.contains(name)) {
                    validation.error("manifest.json", 0, "The package contains an unsupported ZIP entry.");
                }
                if (!seen.add(name == null ? "" : name)) {
                    validation.error("manifest.json", 0, "The package contains a duplicate ZIP entry.");
                }
                byte[] content = readEntry(input, totalUncompressed, validation, name == null ? "manifest.json" : name);
                if (name != null && SUPPORTED_FILES.contains(name) && !entries.containsKey(name)) {
                    entries.put(name, content);
                }
                input.closeEntry();
            }
        } catch (IOException ex) {
            validation.error("manifest.json", 0, "The uploaded file is not a readable UTF-8 ZIP package.");
            return Map.of();
        }

        return entries;
    }

    private byte[] readEntry(ZipInputStream input, int[] totalUncompressed, Validation validation, String filename)
            throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) {
            totalUncompressed[0] += read;
            if (output.size() + read > MAX_ENTRY_BYTES || totalUncompressed[0] > maxUploadBytes) {
                validation.error(filename, 0, "The ZIP package expands beyond the permitted size.");
                throw new IOException("ZIP entry limit exceeded");
            }
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private Integer validateManifest(byte[] manifestBytes, Validation validation) {
        try {
            JsonNode manifest = objectMapper.readTree(manifestBytes);
            if (manifest == null || !manifest.isObject()
                    || manifest.size() != 2
                    || !manifest.path("format").isTextual()
                    || !manifest.path("version").isInt()
                    || !FORMAT.equals(manifest.path("format").asText())) {
                validation.error("manifest.json", 1, "Manifest must contain exactly the supported format and version.");
                return null;
            }
            int version = manifest.path("version").asInt();
            if (version != VERSION && version != VERSION_2
                    && version != VERSION_3 && version != CURRENT_VERSION) {
                validation.error("manifest.json", 1, "Manifest version is not supported.");
                return null;
            }
            return version;
        } catch (Exception ex) {
            validation.error("manifest.json", 1, "Manifest is not valid UTF-8 JSON.");
            return null;
        }
    }

    private List<String> requiredFiles(int version) {
        return switch (version) {
            case VERSION -> REQUIRED_FILES_V1;
            case VERSION_2 -> REQUIRED_FILES_V2;
            case VERSION_3 -> REQUIRED_FILES_V3;
            case CURRENT_VERSION -> REQUIRED_FILES_V4;
            default -> throw new IllegalArgumentException("Unsupported migration version.");
        };
    }

    private List<CsvRecord> parseCanonicalCsv(String filename, byte[] bytes, List<String> expectedHeader,
                                               Validation validation) {
        String csv = decodeUtf8(bytes, filename, validation);
        if (csv == null) {
            return List.of();
        }
        List<CsvRow> parsedRows = parseCsvRows(filename, csv, validation);
        if (parsedRows.isEmpty()) {
            validation.error(filename, 1, "CSV file must contain the canonical header row.");
            return List.of();
        }
        CsvRow header = parsedRows.get(0);
        if (!header.values.equals(expectedHeader)) {
            validation.error(filename, header.lineNumber,
                "Header must exactly match the required canonical header order.");
            return List.of();
        }

        List<CsvRecord> records = new ArrayList<>();
        for (int rowIndex = 1; rowIndex < parsedRows.size(); rowIndex++) {
            CsvRow row = parsedRows.get(rowIndex);
            if (row.values.size() != expectedHeader.size()) {
                validation.error(filename, row.lineNumber,
                    "CSV row has the wrong number of columns for its canonical header.");
                continue;
            }
            Map<String, String> fields = new LinkedHashMap<>();
            for (int index = 0; index < expectedHeader.size(); index++) {
                String cell = row.values.get(index);
                if (cell.length() > MAX_TEXT_CELL_CHARS) {
                    validation.error(filename, row.lineNumber, "A CSV field exceeds the permitted length.");
                }
                fields.put(expectedHeader.get(index), cell);
            }
            records.add(new CsvRecord(filename, row.lineNumber, fields));
        }
        return records;
    }

    private String decodeUtf8(byte[] bytes, String filename, Validation validation) {
        try {
            CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
            String decoded = decoder.decode(ByteBuffer.wrap(bytes)).toString();
            if (decoded.indexOf('\u0000') >= 0) {
                validation.error(filename, 0, "CSV content contains an unsupported control character.");
                return null;
            }
            return decoded.startsWith("\uFEFF") ? decoded.substring(1) : decoded;
        } catch (CharacterCodingException ex) {
            validation.error(filename, 0, "CSV file is not valid UTF-8.");
            return null;
        }
    }

    private List<CsvRow> parseCsvRows(String filename, String csv, Validation validation) {
        List<CsvRow> rows = new ArrayList<>();
        List<String> values = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        boolean afterQuote = false;
        boolean hasRecordData = false;
        int line = 1;
        int recordLine = 1;

        for (int index = 0; index < csv.length(); index++) {
            char ch = csv.charAt(index);
            if (quoted) {
                if (ch == '"') {
                    if (index + 1 < csv.length() && csv.charAt(index + 1) == '"') {
                        field.append('"');
                        index++;
                    } else {
                        quoted = false;
                        afterQuote = true;
                    }
                } else if (ch == '\r' || ch == '\n') {
                    if (ch == '\r' && index + 1 < csv.length() && csv.charAt(index + 1) == '\n') {
                        index++;
                    }
                    field.append('\n');
                    line++;
                } else {
                    field.append(ch);
                }
                continue;
            }

            if (afterQuote) {
                if (ch == ',') {
                    values.add(field.toString());
                    field.setLength(0);
                    afterQuote = false;
                    hasRecordData = true;
                } else if (ch == '\r' || ch == '\n') {
                    if (ch == '\r' && index + 1 < csv.length() && csv.charAt(index + 1) == '\n') {
                        index++;
                    }
                    values.add(field.toString());
                    rows.add(new CsvRow(recordLine, List.copyOf(values)));
                    values.clear();
                    field.setLength(0);
                    afterQuote = false;
                    hasRecordData = false;
                    line++;
                    recordLine = line;
                } else {
                    validation.error(filename, line, "Unexpected content after a quoted CSV field.");
                    return rows;
                }
                continue;
            }

            if (ch == '"') {
                if (field.isEmpty()) {
                    quoted = true;
                    hasRecordData = true;
                } else {
                    validation.error(filename, line, "Quote characters must begin a CSV field.");
                    return rows;
                }
            } else if (ch == ',') {
                values.add(field.toString());
                field.setLength(0);
                hasRecordData = true;
            } else if (ch == '\r' || ch == '\n') {
                if (ch == '\r' && index + 1 < csv.length() && csv.charAt(index + 1) == '\n') {
                    index++;
                }
                values.add(field.toString());
                rows.add(new CsvRow(recordLine, List.copyOf(values)));
                values.clear();
                field.setLength(0);
                hasRecordData = false;
                line++;
                recordLine = line;
            } else {
                field.append(ch);
                hasRecordData = true;
            }
        }

        if (quoted) {
            validation.error(filename, recordLine, "CSV file has an unterminated quoted field.");
        } else if (hasRecordData || !values.isEmpty() || !field.isEmpty()) {
            values.add(field.toString());
            rows.add(new CsvRow(recordLine, List.copyOf(values)));
        }
        return rows;
    }

    private MigrationPlan toPlan(int version, Map<String, List<CsvRecord>> csv, Map<String, Integer> rowCounts,
                                 Validation validation) {
        List<AccountRow> accounts = new ArrayList<>();
        Set<String> accountSources = new HashSet<>();
        Set<String> accountNumbers = new HashSet<>();
        for (CsvRecord row : csv.get("accounts.csv")) {
            int before = validation.size();
            String source = sourceId(row, "source_id", accountSources, validation);
            String accountNumber = uniqueText(row, "account_number", 255, accountNumbers, "account number", validation);
            String accountName = requiredText(row, "account_name", 255, validation);
            AccountType accountType = enumValue(row, "account_type", AccountType.class, validation);
            String description = requiredText(row, "description", 255, validation);
            Boolean active = boolValue(row, "is_active", validation);
            AccountCategory category = version >= VERSION_2
                ? optionalEnumValue(row, "category", AccountCategory.class, validation) : null;
            String parentAccountSourceId = version >= VERSION_2
                ? identifier(row, "parent_account_source_id", false, validation) : null;
            if (validation.size() == before) {
                accounts.add(new AccountRow(row, source, accountNumber, accountName, accountType, description, active,
                    category, parentAccountSourceId));
            }
        }

        List<CustomerRow> customers = new ArrayList<>();
        Set<String> customerSources = new HashSet<>();
        Set<String> customerEmails = new HashSet<>();
        for (CsvRecord row : csv.get("customers.csv")) {
            int before = validation.size();
            String source = sourceId(row, "source_id", customerSources, validation);
            String name = requiredText(row, "name", 255, validation);
            String email = uniqueEmail(row, "email", customerEmails, validation);
            String businessName = requiredText(row, "business_name", 255, validation);
            String address = requiredText(row, "address", 255, validation);
            String city = requiredText(row, "city", 255, validation);
            String province = requiredText(row, "province", 255, validation);
            String postalCode = requiredText(row, "postal_code", 255, validation);
            String country = requiredText(row, "country", 255, validation);
            String businessNumber = optionalText(row, "business_number", 255, validation);
            String gstNumber = optionalText(row, "gst_number", 255, validation);
            if (validation.size() == before) {
                customers.add(new CustomerRow(row, source, name, email, businessName, address, city, province,
                    postalCode, country, businessNumber, gstNumber));
            }
        }

        List<VendorRow> vendors = new ArrayList<>();
        Set<String> vendorSources = new HashSet<>();
        Set<String> vendorEmails = new HashSet<>();
        for (CsvRecord row : csv.get("vendors.csv")) {
            int before = validation.size();
            String source = sourceId(row, "source_id", vendorSources, validation);
            String name = requiredText(row, "name", 255, validation);
            String email = uniqueEmail(row, "email", vendorEmails, validation);
            String businessName = requiredText(row, "business_name", 255, validation);
            String address = requiredText(row, "address", 255, validation);
            String city = requiredText(row, "city", 255, validation);
            String province = requiredText(row, "province", 255, validation);
            String postalCode = requiredText(row, "postal_code", 255, validation);
            String country = requiredText(row, "country", 255, validation);
            String businessNumber = optionalText(row, "business_number", 255, validation);
            String gstNumber = optionalText(row, "gst_number", 255, validation);
            String qstNumber = optionalText(row, "qst_number", 255, validation);
            if (validation.size() == before) {
                vendors.add(new VendorRow(row, source, name, email, businessName, address, city, province,
                    postalCode, country, businessNumber, gstNumber, qstNumber));
            }
        }

        List<InvoiceRow> invoices = new ArrayList<>();
        Set<String> invoiceSources = new HashSet<>();
        Set<String> invoiceNumbers = new HashSet<>();
        for (CsvRecord row : csv.get("invoices.csv")) {
            int before = validation.size();
            String source = sourceId(row, "source_id", invoiceSources, validation);
            String invoiceNumber = uniqueText(row, "invoice_number", 255, invoiceNumbers, "invoice number", validation);
            String customerSource = identifier(row, "customer_source_id", true, validation);
            LocalDate invoiceDate = dateValue(row, "invoice_date", validation);
            LocalDate dueDate = dateValue(row, "due_date", validation);
            InvoiceStatus status = enumValue(row, "status", InvoiceStatus.class, validation);
            if (status == InvoiceStatus.CREDITED && version < VERSION_3) {
                validation.error(row.filename, row.lineNumber,
                    "CREDITED invoices are unsupported because credit notes are excluded from this package.");
                status = null;
            }
            BigDecimal subtotal = money(row, "subtotal", validation);
            BigDecimal gst = money(row, "gst_amount", validation);
            BigDecimal hst = money(row, "hst_amount", validation);
            BigDecimal qst = money(row, "qst_amount", validation);
            BigDecimal total = money(row, "total_amount", validation);
            BigDecimal paid = money(row, version >= VERSION_2 ? "opening_paid_amount" : "paid_amount", validation);
            String taxRegime = optionalText(row, "tax_regime", 30, validation);
            String notes = optionalText(row, "notes", 1000, validation);
            BigDecimal otherTax = version >= CURRENT_VERSION
                    ? money(row, "other_tax_amount", validation) : BigDecimal.ZERO.setScale(2);
            if (validation.size() == before) {
                invoices.add(new InvoiceRow(row, source, invoiceNumber, customerSource, invoiceDate, dueDate, status,
                    subtotal, gst, hst, qst, total, paid, taxRegime, notes, otherTax));
            }
        }

        List<InvoiceLineRow> invoiceLines = new ArrayList<>();
        Set<String> invoiceLineSources = new HashSet<>();
        for (CsvRecord row : csv.get("invoice_lines.csv")) {
            int before = validation.size();
            String source = sourceId(row, "source_id", invoiceLineSources, validation);
            String invoiceSource = identifier(row, "invoice_source_id", true, validation);
            Integer lineNumber = positiveInteger(row, "line_number", validation);
            String description = requiredText(row, "description", 255, validation);
            BigDecimal quantity = money(row, "quantity", validation);
            BigDecimal unitPrice = money(row, "unit_price", validation);
            BigDecimal total = money(row, "total", validation);
            if (validation.size() == before) {
                invoiceLines.add(new InvoiceLineRow(row, source, invoiceSource, lineNumber, description,
                    quantity, unitPrice, total));
            }
        }

        List<BillRow> bills = new ArrayList<>();
        Set<String> billSources = new HashSet<>();
        Set<String> billNumbers = new HashSet<>();
        for (CsvRecord row : csv.get("bills.csv")) {
            int before = validation.size();
            String source = sourceId(row, "source_id", billSources, validation);
            String billNumber = uniqueText(row, "bill_number", 255, billNumbers, "bill number", validation);
            String vendorSource = identifier(row, "vendor_source_id", true, validation);
            LocalDate billDate = dateValue(row, "bill_date", validation);
            LocalDate dueDate = dateValue(row, "due_date", validation);
            BillStatus status = enumValue(row, "status", BillStatus.class, validation);
            BigDecimal subtotal = money(row, "subtotal", validation);
            BigDecimal gst = money(row, "gst_amount", validation);
            BigDecimal hst = money(row, "hst_amount", validation);
            BigDecimal qst = money(row, "qst_amount", validation);
            BigDecimal total = money(row, "total_amount", validation);
            BigDecimal paid = money(row, version >= VERSION_2 ? "opening_paid_amount" : "paid_amount", validation);
            String taxRegime = version >= VERSION_2 ? optionalText(row, "tax_regime", 30, validation) : null;
            String notes = optionalText(row, "notes", 1000, validation);
            BigDecimal otherTax = version >= CURRENT_VERSION
                    ? money(row, "other_tax_amount", validation) : BigDecimal.ZERO.setScale(2);
            if (validation.size() == before) {
                bills.add(new BillRow(row, source, billNumber, vendorSource, billDate, dueDate, status,
                    subtotal, gst, hst, qst, total, paid, taxRegime, notes, otherTax));
            }
        }

        List<BillLineRow> billLines = new ArrayList<>();
        Set<String> billLineSources = new HashSet<>();
        for (CsvRecord row : csv.get("bill_lines.csv")) {
            int before = validation.size();
            String source = sourceId(row, "source_id", billLineSources, validation);
            String billSource = identifier(row, "bill_source_id", true, validation);
            Integer lineNumber = positiveInteger(row, "line_number", validation);
            String expenseAccountSource = identifier(row, "expense_account_source_id", false, validation);
            String description = requiredText(row, "description", 255, validation);
            BigDecimal quantity = money(row, "quantity", validation);
            BigDecimal unitPrice = money(row, "unit_price", validation);
            BigDecimal total = money(row, "total", validation);
            if (validation.size() == before) {
                billLines.add(new BillLineRow(row, source, billSource, lineNumber, expenseAccountSource,
                    description, quantity, unitPrice, total));
            }
        }

        List<JournalRow> journals = new ArrayList<>();
        Set<String> journalSources = new HashSet<>();
        Set<String> journalNumbers = new HashSet<>();
        for (CsvRecord row : csv.get("journal_entries.csv")) {
            int before = validation.size();
            String source = sourceId(row, "source_id", journalSources, validation);
            String journalNumber = uniqueText(row, "journal_number", 255, journalNumbers, "journal number", validation);
            LocalDate journalDate = dateValue(row, "journal_date", validation);
            String narrative = requiredText(row, "narrative", 255, validation);
            String reference = optionalText(row, "reference", 500, validation);
            JournalStatus status = enumValue(row, "status", JournalStatus.class, validation);
            LocalDateTime postedDate = dateTimeValue(row, "posted_date", validation);
            String postedBy = optionalText(row, "posted_by", 500, validation);
            if (validation.size() == before) {
                journals.add(new JournalRow(row, source, journalNumber, journalDate, narrative, reference, status,
                    postedDate, postedBy));
            }
        }

        List<JournalLineRow> journalLines = new ArrayList<>();
        Set<String> journalLineSources = new HashSet<>();
        for (CsvRecord row : csv.get("journal_lines.csv")) {
            int before = validation.size();
            String source = sourceId(row, "source_id", journalLineSources, validation);
            String journalSource = identifier(row, "journal_source_id", true, validation);
            Integer lineNumber = positiveInteger(row, "line_number", validation);
            String accountSource = identifier(row, "account_source_id", true, validation);
            BigDecimal debit = money(row, "debit", validation);
            BigDecimal credit = money(row, "credit", validation);
            Boolean cleared = boolValue(row, "cleared", validation);
            String description = optionalText(row, "description", 500, validation);
            if (validation.size() == before) {
                journalLines.add(new JournalLineRow(row, source, journalSource, lineNumber, accountSource, debit,
                    credit, cleared, description));
            }
        }

        List<TaxAgencyRow> taxAgencies = version >= VERSION_2
            ? parseTaxAgencies(csv.get("tax_agencies.csv"), validation) : List.of();
        List<TaxItemRow> taxItems = version >= VERSION_2
            ? parseTaxItems(csv.get("tax_items.csv"), validation) : List.of();
        List<TaxGroupRow> taxGroups = version >= VERSION_2
            ? parseTaxGroups(csv.get("tax_groups.csv"), validation) : List.of();
        List<TaxGroupItemRow> taxGroupItems = version >= VERSION_2
            ? parseTaxGroupItems(csv.get("tax_group_items.csv"), validation) : List.of();
        List<TaxCodeRow> taxCodes = version >= VERSION_2
            ? parseTaxCodes(csv.get("tax_codes.csv"), validation) : List.of();
        List<PaymentRow> payments = version >= VERSION_2
            ? parsePayments(csv.get("payments.csv"), validation) : List.of();
        List<BillPaymentRow> billPayments = version >= VERSION_2
            ? parseBillPayments(csv.get("bill_payments.csv"), validation) : List.of();

        List<CreditNoteRow> creditNotes = version >= VERSION_3
            ? parseCreditNotes(csv.get("credit_notes.csv"), version, validation) : List.of();
        List<CreditNoteLineRow> creditNoteLines = version >= VERSION_3
            ? parseCreditNoteLines(csv.get("credit_note_lines.csv"), validation) : List.of();
        List<TaxDocumentLineRow> taxDocumentLines = version >= CURRENT_VERSION
                ? parseTaxDocumentLines(csv.get("tax_document_lines.csv"), validation) : List.of();

        return new MigrationPlan(version, rowCounts, accounts, customers, vendors, invoices, invoiceLines, bills,
            billLines, journals, journalLines, taxAgencies, taxItems, taxGroups, taxGroupItems, taxCodes,
            payments, billPayments, creditNotes, creditNoteLines, taxDocumentLines);
    }

    private List<TaxAgencyRow> parseTaxAgencies(List<CsvRecord> rows, Validation validation) {
        List<TaxAgencyRow> result = new ArrayList<>();
        Set<String> sources = new HashSet<>();
        Set<String> codes = new HashSet<>();
        for (CsvRecord row : rows) {
            int before = validation.size();
            String source = sourceId(row, "source_id", sources, validation);
            String code = uniqueText(row, "code", 255, codes, "tax agency code", validation);
            String name = requiredText(row, "name", 255, validation);
            String address = optionalText(row, "address", 500, validation);
            String website = optionalText(row, "website", 255, validation);
            String accountNumber = optionalText(row, "account_number", 255, validation);
            Boolean active = boolValue(row, "is_active", validation);
            if (validation.size() == before) {
                result.add(new TaxAgencyRow(row, source, code, name, address, website, accountNumber, active));
            }
        }
        return result;
    }

    private List<TaxItemRow> parseTaxItems(List<CsvRecord> rows, Validation validation) {
        List<TaxItemRow> result = new ArrayList<>();
        Set<String> sources = new HashSet<>();
        Set<String> codes = new HashSet<>();
        for (CsvRecord row : rows) {
            int before = validation.size();
            String source = sourceId(row, "source_id", sources, validation);
            String code = uniqueText(row, "code", 255, codes, "tax item code", validation);
            String name = requiredText(row, "name", 255, validation);
            BigDecimal rate = rateValue(row, "rate", validation);
            Boolean forSales = boolValue(row, "for_sales", validation);
            Boolean forPurchases = boolValue(row, "for_purchases", validation);
            String salesReturnLine = optionalText(row, "sales_return_line", 20, validation);
            String purchaseReturnLine = optionalText(row, "purchase_return_line", 20, validation);
            String agencySourceId = identifier(row, "agency_source_id", true, validation);
            String payableAccountSourceId = identifier(row, "payable_account_source_id", false, validation);
            String itcAccountSourceId = identifier(row, "itc_account_source_id", false, validation);
            Boolean active = boolValue(row, "is_active", validation);
            if (validation.size() == before) {
                result.add(new TaxItemRow(row, source, code, name, rate, forSales, forPurchases, salesReturnLine,
                    purchaseReturnLine, agencySourceId, payableAccountSourceId, itcAccountSourceId, active));
            }
        }
        return result;
    }

    private List<TaxGroupRow> parseTaxGroups(List<CsvRecord> rows, Validation validation) {
        List<TaxGroupRow> result = new ArrayList<>();
        Set<String> sources = new HashSet<>();
        Set<String> codes = new HashSet<>();
        for (CsvRecord row : rows) {
            int before = validation.size();
            String source = sourceId(row, "source_id", sources, validation);
            String code = uniqueText(row, "code", 255, codes, "tax group code", validation);
            String name = requiredText(row, "name", 255, validation);
            Boolean active = boolValue(row, "is_active", validation);
            if (validation.size() == before) {
                result.add(new TaxGroupRow(row, source, code, name, active));
            }
        }
        return result;
    }

    private List<TaxGroupItemRow> parseTaxGroupItems(List<CsvRecord> rows, Validation validation) {
        List<TaxGroupItemRow> result = new ArrayList<>();
        Set<String> sources = new HashSet<>();
        Set<String> pairs = new HashSet<>();
        for (CsvRecord row : rows) {
            int before = validation.size();
            String source = sourceId(row, "source_id", sources, validation);
            String groupSourceId = identifier(row, "tax_group_source_id", true, validation);
            String itemSourceId = identifier(row, "tax_item_source_id", true, validation);
            if (groupSourceId != null && itemSourceId != null
                    && !pairs.add(groupSourceId + '\u0000' + itemSourceId)) {
                validation.error(row.filename, row.lineNumber,
                    "A tax group cannot contain the same tax item more than once.");
            }
            if (validation.size() == before) {
                result.add(new TaxGroupItemRow(row, source, groupSourceId, itemSourceId));
            }
        }
        return result;
    }

    private List<TaxCodeRow> parseTaxCodes(List<CsvRecord> rows, Validation validation) {
        List<TaxCodeRow> result = new ArrayList<>();
        Set<String> sources = new HashSet<>();
        Set<String> codes = new HashSet<>();
        for (CsvRecord row : rows) {
            int before = validation.size();
            String source = sourceId(row, "source_id", sources, validation);
            String code = uniqueText(row, "code", 255, codes, "tax code", validation);
            String name = requiredText(row, "name", 255, validation);
            String salesGroupSourceId = identifier(row, "sales_group_source_id", false, validation);
            String purchaseGroupSourceId = identifier(row, "purchase_group_source_id", false, validation);
            Boolean active = boolValue(row, "is_active", validation);
            if (salesGroupSourceId == null && purchaseGroupSourceId == null) {
                validation.error(row.filename, row.lineNumber,
                    "A tax code must reference a sales group, a purchase group, or both.");
            }
            if (validation.size() == before) {
                result.add(new TaxCodeRow(row, source, code, name, salesGroupSourceId, purchaseGroupSourceId, active));
            }
        }
        return result;
    }

    private List<PaymentRow> parsePayments(List<CsvRecord> rows, Validation validation) {
        List<PaymentRow> result = new ArrayList<>();
        Set<String> sources = new HashSet<>();
        Set<String> transactionIds = new HashSet<>();
        for (CsvRecord row : rows) {
            int before = validation.size();
            String source = sourceId(row, "source_id", sources, validation);
            String invoiceSourceId = identifier(row, "invoice_source_id", true, validation);
            String bankAccountSourceId = identifier(row, "bank_account_source_id", false, validation);
            String arAccountSourceId = identifier(row, "ar_account_source_id", false, validation);
            BigDecimal amount = money(row, "amount", validation);
            LocalDate paymentDate = dateValue(row, "payment_date", validation);
            PaymentMethod method = enumValue(row, "payment_method", PaymentMethod.class, validation);
            PaymentStatus status = enumValue(row, "status", PaymentStatus.class, validation);
            String transactionId = uniqueText(row, "transaction_id", 255, transactionIds,
                "payment transaction ID", validation);
            String notes = optionalText(row, "notes", 500, validation);
            if (amount != null && amount.signum() <= 0) {
                validation.error(row.filename, row.lineNumber, "amount must be greater than zero.");
            }
            if (validation.size() == before) {
                result.add(new PaymentRow(row, source, invoiceSourceId, bankAccountSourceId, arAccountSourceId,
                    amount, paymentDate, method, status, transactionId, notes));
            }
        }
        return result;
    }

    private List<BillPaymentRow> parseBillPayments(List<CsvRecord> rows, Validation validation) {
        List<BillPaymentRow> result = new ArrayList<>();
        Set<String> sources = new HashSet<>();
        Set<String> transactionIds = new HashSet<>();
        for (CsvRecord row : rows) {
            int before = validation.size();
            String source = sourceId(row, "source_id", sources, validation);
            String billSourceId = identifier(row, "bill_source_id", true, validation);
            String bankAccountSourceId = identifier(row, "bank_account_source_id", false, validation);
            BigDecimal amount = money(row, "amount", validation);
            LocalDate paymentDate = dateValue(row, "payment_date", validation);
            PaymentMethod method = enumValue(row, "payment_method", PaymentMethod.class, validation);
            PaymentStatus status = enumValue(row, "status", PaymentStatus.class, validation);
            String transactionId = uniqueText(row, "transaction_id", 255, transactionIds,
                "bill payment transaction ID", validation);
            String notes = optionalText(row, "notes", 500, validation);
            if (amount != null && amount.signum() <= 0) {
                validation.error(row.filename, row.lineNumber, "amount must be greater than zero.");
            }
            if (validation.size() == before) {
                result.add(new BillPaymentRow(row, source, billSourceId, bankAccountSourceId, amount,
                    paymentDate, method, status, transactionId, notes));
            }
        }
        return result;
    }

    private List<CreditNoteRow> parseCreditNotes(List<CsvRecord> rows, int version, Validation validation) {
        List<CreditNoteRow> result = new ArrayList<>();
        Set<String> sources = new HashSet<>();
        Set<String> numbers = new HashSet<>();
        for (CsvRecord row : rows) {
            int before = validation.size();
            String source = sourceId(row, "source_id", sources, validation);
            String number = uniqueText(row, "credit_note_number", 255, numbers,
                "credit note number", validation);
            String invoiceSourceId = identifier(row, "invoice_source_id", true, validation);
            LocalDate date = dateValue(row, "credit_note_date", validation);
            CreditNoteStatus status = enumValue(row, "status", CreditNoteStatus.class, validation);
            String reason = requiredText(row, "reason", 1000, validation);
            BigDecimal subtotal = money(row, "subtotal", validation);
            BigDecimal gst = money(row, "gst_amount", validation);
            BigDecimal hst = money(row, "hst_amount", validation);
            BigDecimal qst = money(row, "qst_amount", validation);
            BigDecimal total = money(row, "total_amount", validation);
            BigDecimal otherTax = version >= CURRENT_VERSION
                    ? money(row, "other_tax_amount", validation) : BigDecimal.ZERO.setScale(2);
            if (validation.size() == before) {
                result.add(new CreditNoteRow(row, source, number, invoiceSourceId, date, status, reason,
                    subtotal, gst, hst, qst, total, otherTax));
            }
        }
        return result;
    }

    private List<CreditNoteLineRow> parseCreditNoteLines(List<CsvRecord> rows, Validation validation) {
        List<CreditNoteLineRow> result = new ArrayList<>();
        Set<String> sources = new HashSet<>();
        for (CsvRecord row : rows) {
            int before = validation.size();
            String source = sourceId(row, "source_id", sources, validation);
            String noteSourceId = identifier(row, "credit_note_source_id", true, validation);
            Integer lineNumber = positiveInteger(row, "line_number", validation);
            String description = requiredText(row, "description", 500, validation);
            BigDecimal quantity = money(row, "quantity", validation);
            BigDecimal unitPrice = money(row, "unit_price", validation);
            BigDecimal total = money(row, "total", validation);
            if (quantity != null && quantity.signum() <= 0) {
                validation.error(row.filename, row.lineNumber, "Credit note line quantity must be greater than zero.");
            }
            if (validation.size() == before) {
                result.add(new CreditNoteLineRow(row, source, noteSourceId, lineNumber,
                    description, quantity, unitPrice, total));
            }
        }
        return result;
    }

    private List<TaxDocumentLineRow> parseTaxDocumentLines(
            List<CsvRecord> rows, Validation validation) {
        List<TaxDocumentLineRow> result = new ArrayList<>();
        Set<String> sources = new HashSet<>();
        Set<String> uniqueDocumentItems = new HashSet<>();
        for (CsvRecord row : rows) {
            int before = validation.size();
            String source = sourceId(row, "source_id", sources, validation);
            String documentType = requiredText(row, "document_type", 20, validation);
            if (documentType != null
                    && !Set.of("INVOICE", "BILL", "CREDIT_NOTE").contains(documentType)) {
                validation.error(row.filename, row.lineNumber,
                        "document_type must be INVOICE, BILL, or CREDIT_NOTE.");
            }
            String documentSourceId = identifier(row, "document_source_id", true, validation);
            String taxItemSourceId = identifier(row, "tax_item_source_id", false, validation);
            String taxItemCode = requiredText(row, "tax_item_code", 40, validation);
            String taxItemName = requiredText(row, "tax_item_name", 255, validation);
            BigDecimal taxRate = rateValue(row, "tax_rate", validation);
            String agencyCode = requiredText(row, "agency_code", 40, validation);
            String agencyName = requiredText(row, "agency_name", 255, validation);
            String payableAccountNumber = optionalText(row, "payable_account_number", 40, validation);
            String itcAccountNumber = optionalText(row, "itc_account_number", 40, validation);
            String salesReturnLine = optionalText(row, "sales_return_line", 20, validation);
            String purchaseReturnLine = optionalText(row, "purchase_return_line", 20, validation);
            Boolean salesTax = boolValue(row, "sales_tax", validation);
            BigDecimal taxableBase = money(row, "taxable_base", validation);
            BigDecimal taxAmount = money(row, "tax_amount", validation);
            if (documentType != null && documentSourceId != null && taxItemCode != null
                    && !uniqueDocumentItems.add(documentType + "\u0000" + documentSourceId
                    + "\u0000" + taxItemCode)) {
                validation.error(row.filename, row.lineNumber,
                        "A document cannot contain duplicate rows for the same tax item code.");
            }
            if (validation.size() == before) {
                result.add(new TaxDocumentLineRow(row, source, documentType, documentSourceId,
                        taxItemSourceId, taxItemCode, taxItemName, taxRate, agencyCode, agencyName,
                        payableAccountNumber, itcAccountNumber, salesReturnLine, purchaseReturnLine,
                        salesTax, taxableBase, taxAmount));
            }
        }
        return result;
    }

    private void validateRelationships(MigrationPlan plan, Validation validation) {
        Set<String> customerSources = sourceSet(plan.customers);
        Set<String> vendorSources = sourceSet(plan.vendors);
        Set<String> accountSources = sourceSet(plan.accounts);
        Set<String> invoiceSources = sourceSet(plan.invoices);
        Set<String> billSources = sourceSet(plan.bills);
        Set<String> journalSources = sourceSet(plan.journals);
        Set<String> taxAgencySources = sourceSet(plan.taxAgencies);
        Set<String> taxItemSources = sourceSet(plan.taxItems);
        Set<String> taxGroupSources = sourceSet(plan.taxGroups);

        validateAccountParents(plan.accounts, accountSources, validation);

        Map<String, BigDecimal> invoicePaymentTotals = new HashMap<>();
        for (PaymentRow payment : plan.payments) {
            if (!invoiceSources.contains(payment.invoiceSourceId)) {
                validation.error(payment.row.filename, payment.row.lineNumber,
                    "invoice_source_id does not identify a row in invoices.csv.");
            }
            validateOptionalAccountReference(payment.row, "bank_account_source_id",
                payment.bankAccountSourceId, accountSources, validation);
            validateOptionalAccountReference(payment.row, "ar_account_source_id",
                payment.arAccountSourceId, accountSources, validation);
            if (isActivePayment(payment.status)) {
                invoicePaymentTotals.merge(payment.invoiceSourceId, payment.amount, BigDecimal::add);
            }
        }
        Map<String, BigDecimal> billPaymentTotals = new HashMap<>();
        for (BillPaymentRow payment : plan.billPayments) {
            if (!billSources.contains(payment.billSourceId)) {
                validation.error(payment.row.filename, payment.row.lineNumber,
                    "bill_source_id does not identify a row in bills.csv.");
            }
            validateOptionalAccountReference(payment.row, "bank_account_source_id",
                payment.bankAccountSourceId, accountSources, validation);
            if (isActivePayment(payment.status)) {
                billPaymentTotals.merge(payment.billSourceId, payment.amount, BigDecimal::add);
            }
        }

        for (TaxItemRow item : plan.taxItems) {
            if (!taxAgencySources.contains(item.agencySourceId)) {
                validation.error(item.row.filename, item.row.lineNumber,
                    "agency_source_id does not identify a row in tax_agencies.csv.");
            }
            validateOptionalAccountReference(item.row, "payable_account_source_id",
                item.payableAccountSourceId, accountSources, validation);
            validateOptionalAccountReference(item.row, "itc_account_source_id",
                item.itcAccountSourceId, accountSources, validation);
        }
        for (TaxGroupItemRow membership : plan.taxGroupItems) {
            if (!taxGroupSources.contains(membership.taxGroupSourceId)) {
                validation.error(membership.row.filename, membership.row.lineNumber,
                    "tax_group_source_id does not identify a row in tax_groups.csv.");
            }
            if (!taxItemSources.contains(membership.taxItemSourceId)) {
                validation.error(membership.row.filename, membership.row.lineNumber,
                    "tax_item_source_id does not identify a row in tax_items.csv.");
            }
        }
        for (TaxCodeRow code : plan.taxCodes) {
            if (code.salesGroupSourceId != null && !taxGroupSources.contains(code.salesGroupSourceId)) {
                validation.error(code.row.filename, code.row.lineNumber,
                    "sales_group_source_id does not identify a row in tax_groups.csv.");
            }
            if (code.purchaseGroupSourceId != null && !taxGroupSources.contains(code.purchaseGroupSourceId)) {
                validation.error(code.row.filename, code.row.lineNumber,
                    "purchase_group_source_id does not identify a row in tax_groups.csv.");
            }
        }

        for (InvoiceRow invoice : plan.invoices) {
            if (!customerSources.contains(invoice.customerSourceId)) {
                validation.error(invoice.row.filename, invoice.row.lineNumber,
                    "customer_source_id does not identify a row in customers.csv.");
            }
            BigDecimal paidAmount = invoice.paidAmount.add(
                invoicePaymentTotals.getOrDefault(invoice.sourceId, BigDecimal.ZERO));
            validateDocumentAmounts(invoice.row, invoice.subtotal, invoice.gstAmount, invoice.hstAmount,
                invoice.qstAmount, invoice.otherTaxAmount, invoice.totalAmount, paidAmount,
                invoice.status == InvoiceStatus.PAID, invoice.status == InvoiceStatus.PARTIALLY_PAID,
                invoice.status == InvoiceStatus.PAID || invoice.status == InvoiceStatus.PARTIALLY_PAID
                        || invoice.status == InvoiceStatus.CREDITED,
                validation);
        }
        for (BillRow bill : plan.bills) {
            if (!vendorSources.contains(bill.vendorSourceId)) {
                validation.error(bill.row.filename, bill.row.lineNumber,
                    "vendor_source_id does not identify a row in vendors.csv.");
            }
            BigDecimal paidAmount = bill.paidAmount.add(
                billPaymentTotals.getOrDefault(bill.sourceId, BigDecimal.ZERO));
            validateDocumentAmounts(bill.row, bill.subtotal, bill.gstAmount, bill.hstAmount,
                bill.qstAmount, bill.otherTaxAmount, bill.totalAmount, paidAmount,
                bill.status == BillStatus.PAID, bill.status == BillStatus.PARTIALLY_PAID,
                bill.status == BillStatus.PAID || bill.status == BillStatus.PARTIALLY_PAID,
                validation);
        }

        Map<String, List<InvoiceLineRow>> invoiceLinesByInvoice = new HashMap<>();
        Set<String> invoiceLineNumbers = new HashSet<>();
        for (InvoiceLineRow line : plan.invoiceLines) {
            if (!invoiceSources.contains(line.invoiceSourceId)) {
                validation.error(line.row.filename, line.row.lineNumber,
                    "invoice_source_id does not identify a row in invoices.csv.");
            }
            validateLineTotal(line.row, line.quantity, line.unitPrice, line.total, validation);
            if (!invoiceLineNumbers.add(line.invoiceSourceId + '\u0000' + line.lineNumber)) {
                validation.error(line.row.filename, line.row.lineNumber,
                    "line_number must be unique within an invoice.");
            }
            invoiceLinesByInvoice.computeIfAbsent(line.invoiceSourceId, unused -> new ArrayList<>()).add(line);
        }
        for (InvoiceRow invoice : plan.invoices) {
            List<InvoiceLineRow> lines = invoiceLinesByInvoice.get(invoice.sourceId);
            if (lines == null || lines.isEmpty()) {
                validation.error(invoice.row.filename, invoice.row.lineNumber,
                    "Each invoice must have at least one row in invoice_lines.csv.");
            } else if (!sameMoney(invoice.subtotal, sumInvoiceLines(lines))) {
                validation.error(invoice.row.filename, invoice.row.lineNumber,
                    "subtotal does not equal the sum of imported invoice line totals.");
            }
        }

        Map<String, InvoiceRow> invoicesBySource = new HashMap<>();
        plan.invoices.forEach(invoice -> invoicesBySource.put(invoice.sourceId, invoice));
        Map<String, List<CreditNoteLineRow>> creditNoteLinesByNote = new HashMap<>();
        Set<String> creditNoteLineNumbers = new HashSet<>();
        for (CreditNoteLineRow line : plan.creditNoteLines) {
            if (!plan.creditNotes.stream().anyMatch(note -> note.sourceId.equals(line.creditNoteSourceId))) {
                validation.error(line.row.filename, line.row.lineNumber,
                    "credit_note_source_id does not identify a row in credit_notes.csv.");
            }
            validateLineTotal(line.row, line.quantity, line.unitPrice, line.total, validation);
            if (!creditNoteLineNumbers.add(line.creditNoteSourceId + '\u0000' + line.lineNumber)) {
                validation.error(line.row.filename, line.row.lineNumber,
                    "line_number must be unique within a credit note.");
            }
            creditNoteLinesByNote.computeIfAbsent(line.creditNoteSourceId, unused -> new ArrayList<>()).add(line);
        }

        Map<String, BigDecimal> issuedCreditTotals = new HashMap<>();
        for (CreditNoteRow note : plan.creditNotes) {
            InvoiceRow invoice = invoicesBySource.get(note.invoiceSourceId);
            if (invoice == null) {
                validation.error(note.row.filename, note.row.lineNumber,
                    "invoice_source_id does not identify a row in invoices.csv.");
                continue;
            }
            if (note.creditNoteDate.isBefore(invoice.invoiceDate)) {
                validation.error(note.row.filename, note.row.lineNumber,
                    "credit_note_date cannot be before its source invoice date.");
            }
            List<CreditNoteLineRow> lines = creditNoteLinesByNote.get(note.sourceId);
            if (lines == null || lines.isEmpty()) {
                validation.error(note.row.filename, note.row.lineNumber,
                    "Each credit note must have at least one row in credit_note_lines.csv.");
            } else if (!sameMoney(note.subtotal, sumCreditNoteLines(lines))) {
                validation.error(note.row.filename, note.row.lineNumber,
                    "subtotal does not equal the sum of imported credit note line totals.");
            }
            if (!sameMoney(note.subtotal.add(note.gstAmount).add(note.hstAmount)
                    .add(note.qstAmount).add(note.otherTaxAmount), note.totalAmount)) {
                validation.error(note.row.filename, note.row.lineNumber,
                    "total_amount must equal subtotal plus all tax amounts.");
            }
            if (!sameMoney(note.gstAmount, prorateTax(invoice.gstAmount, note.subtotal, invoice.subtotal))
                    || !sameMoney(note.hstAmount, prorateTax(invoice.hstAmount, note.subtotal, invoice.subtotal))
                    || !sameMoney(note.qstAmount, prorateTax(invoice.qstAmount, note.subtotal, invoice.subtotal))
                    || !sameMoney(note.otherTaxAmount,
                            prorateTax(invoice.otherTaxAmount, note.subtotal, invoice.subtotal))) {
                validation.error(note.row.filename, note.row.lineNumber,
                    "Credit note taxes must be prorated from the source invoice's tax treatment.");
            }
            if (note.status == CreditNoteStatus.ISSUED) {
                issuedCreditTotals.merge(note.invoiceSourceId, note.totalAmount, BigDecimal::add);
            }
        }
        for (InvoiceRow invoice : plan.invoices) {
            BigDecimal issuedCredits = issuedCreditTotals.getOrDefault(invoice.sourceId, BigDecimal.ZERO);
            if (issuedCredits.compareTo(invoice.totalAmount) > 0) {
                validation.error(invoice.row.filename, invoice.row.lineNumber,
                    "Issued credit notes cannot exceed the invoice total.");
            }
            if (invoice.status == InvoiceStatus.PAID && issuedCredits.signum() > 0) {
                validation.error(invoice.row.filename, invoice.row.lineNumber,
                        "A PAID invoice cannot also have issued credit notes; use CREDITED when the invoice is fully credited.");
            }
            if (invoice.status == InvoiceStatus.CREDITED
                    && (issuedCredits.signum() == 0
                        || invoice.paidAmount.add(invoicePaymentTotals.getOrDefault(invoice.sourceId, BigDecimal.ZERO))
                            .add(issuedCredits).compareTo(invoice.totalAmount) < 0)) {
                validation.error(invoice.row.filename, invoice.row.lineNumber,
                    "A CREDITED invoice must have issued credit notes and no remaining balance.");
            }
        }

        Map<String, List<BillLineRow>> billLinesByBill = new HashMap<>();
        Set<String> billLineNumbers = new HashSet<>();
        for (BillLineRow line : plan.billLines) {
            if (!billSources.contains(line.billSourceId)) {
                validation.error(line.row.filename, line.row.lineNumber,
                    "bill_source_id does not identify a row in bills.csv.");
            }
            if (line.expenseAccountSourceId != null && !accountSources.contains(line.expenseAccountSourceId)) {
                validation.error(line.row.filename, line.row.lineNumber,
                    "expense_account_source_id does not identify a row in accounts.csv.");
            }
            validateLineTotal(line.row, line.quantity, line.unitPrice, line.total, validation);
            if (!billLineNumbers.add(line.billSourceId + '\u0000' + line.lineNumber)) {
                validation.error(line.row.filename, line.row.lineNumber,
                    "line_number must be unique within a bill.");
            }
            billLinesByBill.computeIfAbsent(line.billSourceId, unused -> new ArrayList<>()).add(line);
        }
        for (BillRow bill : plan.bills) {
            List<BillLineRow> lines = billLinesByBill.get(bill.sourceId);
            if (lines == null || lines.isEmpty()) {
                validation.error(bill.row.filename, bill.row.lineNumber,
                    "Each bill must have at least one row in bill_lines.csv.");
            } else if (!sameMoney(bill.subtotal, sumBillLines(lines))) {
                validation.error(bill.row.filename, bill.row.lineNumber,
                    "subtotal does not equal the sum of imported bill line totals.");
            }
        }

        Map<String, List<JournalLineRow>> linesByJournal = new HashMap<>();
        Set<String> journalLineNumbers = new HashSet<>();
        for (JournalLineRow line : plan.journalLines) {
            if (!journalSources.contains(line.journalSourceId)) {
                validation.error(line.row.filename, line.row.lineNumber,
                    "journal_source_id does not identify a row in journal_entries.csv.");
            }
            if (!accountSources.contains(line.accountSourceId)) {
                validation.error(line.row.filename, line.row.lineNumber,
                    "account_source_id does not identify a row in accounts.csv.");
            }
            if (line.debit.signum() == 0 && line.credit.signum() == 0
                    || line.debit.signum() > 0 && line.credit.signum() > 0) {
                validation.error(line.row.filename, line.row.lineNumber,
                    "A journal line must contain either a debit or a credit greater than zero.");
            }
            if (!journalLineNumbers.add(line.journalSourceId + '\u0000' + line.lineNumber)) {
                validation.error(line.row.filename, line.row.lineNumber,
                    "line_number must be unique within a journal entry.");
            }
            linesByJournal.computeIfAbsent(line.journalSourceId, unused -> new ArrayList<>()).add(line);
        }
        for (JournalRow journal : plan.journals) {
            List<JournalLineRow> lines = linesByJournal.get(journal.sourceId);
            if (lines == null || lines.size() < 2) {
                validation.error(journal.row.filename, journal.row.lineNumber,
                    "Each journal entry must have at least two rows in journal_lines.csv.");
                continue;
            }
            BigDecimal debit = lines.stream().map(JournalLineRow::debit).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal credit = lines.stream().map(JournalLineRow::credit).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (!sameMoney(debit, credit)) {
                validation.error(journal.row.filename, journal.row.lineNumber,
                    "Journal debits must equal journal credits.");
            }
        }

        for (TaxDocumentLineRow taxLine : plan.taxDocumentLines) {
            boolean documentExists = switch (taxLine.documentType) {
                case "INVOICE" -> invoiceSources.contains(taxLine.documentSourceId);
                case "BILL" -> billSources.contains(taxLine.documentSourceId);
                case "CREDIT_NOTE" -> plan.creditNotes.stream()
                        .anyMatch(note -> note.sourceId.equals(taxLine.documentSourceId));
                default -> false;
            };
            if (!documentExists) {
                validation.error(taxLine.row.filename, taxLine.row.lineNumber,
                        "document_source_id does not identify a source document in this package.");
            }
            if (taxLine.taxItemSourceId != null && !taxItemSources.contains(taxLine.taxItemSourceId)) {
                validation.error(taxLine.row.filename, taxLine.row.lineNumber,
                        "tax_item_source_id does not identify a row in tax_items.csv.");
            }
            boolean salesDocument = "INVOICE".equals(taxLine.documentType)
                    || "CREDIT_NOTE".equals(taxLine.documentType);
            if (taxLine.salesTax != salesDocument) {
                validation.error(taxLine.row.filename, taxLine.row.lineNumber,
                        "sales_tax must match the document type.");
            }
        }
        if (plan.version >= CURRENT_VERSION) {
            validateTaxSnapshotTotals(plan, validation);
        }
    }

    private void validateTaxSnapshotTotals(MigrationPlan plan, Validation validation) {
        Map<String, List<TaxDocumentLineRow>> snapshotsByDocument = new HashMap<>();
        for (TaxDocumentLineRow line : plan.taxDocumentLines) {
            snapshotsByDocument.computeIfAbsent(
                    line.documentType + "\u0000" + line.documentSourceId, unused -> new ArrayList<>()).add(line);
        }
        for (InvoiceRow invoice : plan.invoices) {
            validateTaxSnapshotTotals(invoice.row, snapshotsByDocument.getOrDefault(
                    "INVOICE\u0000" + invoice.sourceId, List.of()), invoice.gstAmount,
                    invoice.hstAmount, invoice.qstAmount, invoice.otherTaxAmount, validation);
        }
        for (BillRow bill : plan.bills) {
            validateTaxSnapshotTotals(bill.row, snapshotsByDocument.getOrDefault(
                    "BILL\u0000" + bill.sourceId, List.of()), bill.gstAmount,
                    bill.hstAmount, bill.qstAmount, bill.otherTaxAmount, validation);
        }
        Map<String, InvoiceRow> invoicesBySource = new HashMap<>();
        plan.invoices.forEach(invoice -> invoicesBySource.put(invoice.sourceId, invoice));
        for (CreditNoteRow note : plan.creditNotes) {
            validateTaxSnapshotTotals(note.row, snapshotsByDocument.getOrDefault(
                    "CREDIT_NOTE\u0000" + note.sourceId, List.of()), note.gstAmount,
                    note.hstAmount, note.qstAmount, note.otherTaxAmount, validation);
            InvoiceRow invoice = invoicesBySource.get(note.invoiceSourceId);
            if (invoice == null) {
                continue;
            }
            Map<String, TaxDocumentLineRow> invoiceLines = new HashMap<>();
            for (TaxDocumentLineRow sourceLine : snapshotsByDocument.getOrDefault(
                    "INVOICE\u0000" + invoice.sourceId, List.of())) {
                invoiceLines.put(sourceLine.taxItemCode, sourceLine);
            }
            List<TaxDocumentLineRow> creditLines = snapshotsByDocument.getOrDefault(
                    "CREDIT_NOTE\u0000" + note.sourceId, List.of());
            for (TaxDocumentLineRow creditLine : creditLines) {
                TaxDocumentLineRow invoiceLine = invoiceLines.get(creditLine.taxItemCode);
                if (invoiceLine == null
                        || !sameTaxTreatment(invoiceLine, creditLine)
                        || !sameMoney(creditLine.taxAmount,
                                prorateTax(invoiceLine.taxAmount, note.subtotal, invoice.subtotal))
                        || !sameMoney(creditLine.taxableBase,
                                prorateTax(invoiceLine.taxableBase, note.subtotal, invoice.subtotal))) {
                    validation.error(creditLine.row.filename, creditLine.row.lineNumber,
                            "Credit note tax snapshots must match the source invoice and be prorated.");
                }
            }
            if (creditLines.size() != invoiceLines.size()) {
                validation.error(note.row.filename, note.row.lineNumber,
                        "A credit note must preserve each source invoice tax snapshot.");
            }
        }
    }

    private void validateTaxSnapshotTotals(
            CsvRecord row,
            List<TaxDocumentLineRow> lines,
            BigDecimal gst,
            BigDecimal hst,
            BigDecimal qst,
            BigDecimal other,
            Validation validation) {
        Map<String, BigDecimal> totals = new HashMap<>();
        totals.put("GST", BigDecimal.ZERO);
        totals.put("HST", BigDecimal.ZERO);
        totals.put("QST", BigDecimal.ZERO);
        totals.put("OTHER", BigDecimal.ZERO);
        for (TaxDocumentLineRow line : lines) {
            String component = TaxCalculationService.component(line.taxItemCode);
            totals.merge(component, line.taxAmount, BigDecimal::add);
        }
        if (!sameMoney(totals.get("GST"), gst) || !sameMoney(totals.get("HST"), hst)
                || !sameMoney(totals.get("QST"), qst) || !sameMoney(totals.get("OTHER"), other)) {
            validation.error(row.filename, row.lineNumber,
                    "Tax document lines must add up to the document's tax totals.");
        }
    }

    private void validateAccountParents(List<AccountRow> accounts, Set<String> accountSources,
                                        Validation validation) {
        Map<String, AccountRow> bySource = new HashMap<>();
        accounts.forEach(account -> bySource.put(account.sourceId, account));
        for (AccountRow account : accounts) {
            if (account.parentAccountSourceId == null) {
                continue;
            }
            if (!accountSources.contains(account.parentAccountSourceId)) {
                validation.error(account.row.filename, account.row.lineNumber,
                    "parent_account_source_id does not identify a row in accounts.csv.");
            } else if (account.sourceId.equals(account.parentAccountSourceId)) {
                validation.error(account.row.filename, account.row.lineNumber,
                    "An account cannot be its own parent.");
            }
        }

        Set<String> checked = new HashSet<>();
        for (AccountRow account : accounts) {
            Map<String, Integer> pathPositions = new HashMap<>();
            List<String> path = new ArrayList<>();
            String current = account.sourceId;
            while (current != null && !checked.contains(current) && bySource.containsKey(current)) {
                Integer previousPosition = pathPositions.putIfAbsent(current, path.size());
                if (previousPosition != null) {
                    AccountRow cycleRow = bySource.get(current);
                    validation.error(cycleRow.row.filename, cycleRow.row.lineNumber,
                        "Account hierarchy cannot contain a cycle.");
                    break;
                }
                path.add(current);
                current = bySource.get(current).parentAccountSourceId;
            }
            checked.addAll(path);
        }
    }

    private void validateOptionalAccountReference(CsvRecord row, String field, String sourceId,
                                                  Set<String> accountSources, Validation validation) {
        if (sourceId != null && !accountSources.contains(sourceId)) {
            validation.error(row.filename, row.lineNumber,
                field + " does not identify a row in accounts.csv.");
        }
    }

    private boolean isActivePayment(PaymentStatus status) {
        return status == PaymentStatus.PENDING || status == PaymentStatus.COMPLETED;
    }

    private boolean sameTaxTreatment(TaxDocumentLineRow source, TaxDocumentLineRow credit) {
        return Objects.equals(source.taxItemSourceId, credit.taxItemSourceId)
                && Objects.equals(source.taxItemCode, credit.taxItemCode)
                && Objects.equals(source.taxItemName, credit.taxItemName)
                && sameMoney(source.taxRate, credit.taxRate)
                && Objects.equals(source.agencyCode, credit.agencyCode)
                && Objects.equals(source.agencyName, credit.agencyName)
                && Objects.equals(source.payableAccountNumber, credit.payableAccountNumber)
                && Objects.equals(source.itcAccountNumber, credit.itcAccountNumber)
                && Objects.equals(source.salesReturnLine, credit.salesReturnLine)
                && Objects.equals(source.purchaseReturnLine, credit.purchaseReturnLine)
                && Objects.equals(source.salesTax, credit.salesTax);
    }

    private void validateDocumentAmounts(CsvRecord row, BigDecimal subtotal, BigDecimal gst, BigDecimal hst,
                                         BigDecimal qst, BigDecimal otherTax, BigDecimal total, BigDecimal paid,
                                         boolean paidStatus, boolean partiallyPaidStatus,
                                         boolean permitsPaidAmount, Validation validation) {
        if (!sameMoney(subtotal.add(gst).add(hst).add(qst).add(otherTax), total)) {
            validation.error(row.filename, row.lineNumber,
                "total_amount must equal subtotal plus all tax amounts.");
        }
        if (paid.compareTo(total) > 0) {
            validation.error(row.filename, row.lineNumber, "paid_amount cannot exceed total_amount.");
        }
        if (paid.signum() > 0 && !permitsPaidAmount) {
            validation.error(row.filename, row.lineNumber,
                    "This document status cannot have active payments or an opening paid amount.");
        }
        if (paidStatus && !sameMoney(paid, total)) {
            validation.error(row.filename, row.lineNumber,
                "A PAID document must have paid_amount equal to total_amount.");
        }
        if (partiallyPaidStatus && (paid.signum() <= 0 || paid.compareTo(total) >= 0)) {
            validation.error(row.filename, row.lineNumber,
                "A PARTIALLY_PAID document must have paid_amount greater than zero and less than total_amount.");
        }
    }

    private void validateLineTotal(CsvRecord row, BigDecimal quantity, BigDecimal unitPrice, BigDecimal total,
                                   Validation validation) {
        BigDecimal calculated = quantity.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
        if (!sameMoney(calculated, total)) {
            validation.error(row.filename, row.lineNumber,
                "total must equal quantity multiplied by unit_price, rounded to two decimal places.");
        }
    }

    private void importPlan(MigrationPlan plan, Company company) {
        Map<String, ChartOfAccount> accounts = new HashMap<>();
        for (AccountRow source : plan.accounts) {
            ChartOfAccount account = new ChartOfAccount();
            account.setCompany(company);
            account.setAccountNumber(source.accountNumber);
            account.setAccountName(source.accountName);
            account.setAccountType(source.accountType);
            account.setDescription(source.description);
            account.setActive(source.active);
            account.setCategory(source.category);
            accounts.put(source.sourceId, accountRepository.save(account));
        }

        for (AccountRow source : plan.accounts) {
            if (source.parentAccountSourceId != null) {
                ChartOfAccount account = accounts.get(source.sourceId);
                account.setParentAccount(accounts.get(source.parentAccountSourceId));
                accountRepository.save(account);
            }
        }

        Map<String, TaxItem> taxItems = plan.version >= VERSION_2
                ? importTaxSetup(plan, company, accounts) : Map.of();

        Map<String, GeneralLedger> ledgers = new HashMap<>();
        for (Map.Entry<String, ChartOfAccount> entry : accounts.entrySet()) {
            GeneralLedger ledger = new GeneralLedger();
            ledger.setCompany(company);
            ledger.setAccount(entry.getValue());
            ledger.setDebitBalance(BigDecimal.ZERO);
            ledger.setCreditBalance(BigDecimal.ZERO);
            ledgers.put(entry.getKey(), ledgerRepository.save(ledger));
        }

        Map<String, Customer> customers = new HashMap<>();
        for (CustomerRow source : plan.customers) {
            Customer customer = new Customer();
            customer.setCompany(company);
            customer.setName(source.name);
            customer.setEmail(source.email);
            customer.setBusinessName(source.businessName);
            customer.setAddress(source.address);
            customer.setCity(source.city);
            customer.setProvince(source.province);
            customer.setPostalCode(source.postalCode);
            customer.setCountry(source.country);
            customer.setBusinessNumber(source.businessNumber);
            customer.setGstNumber(source.gstNumber);
            customers.put(source.sourceId, customerRepository.save(customer));
        }

        Map<String, Vendor> vendors = new HashMap<>();
        for (VendorRow source : plan.vendors) {
            Vendor vendor = new Vendor();
            vendor.setCompany(company);
            vendor.setName(source.name);
            vendor.setEmail(source.email);
            vendor.setBusinessName(source.businessName);
            vendor.setAddress(source.address);
            vendor.setCity(source.city);
            vendor.setProvince(source.province);
            vendor.setPostalCode(source.postalCode);
            vendor.setCountry(source.country);
            vendor.setBusinessNumber(source.businessNumber);
            vendor.setGstNumber(source.gstNumber);
            vendor.setQstNumber(source.qstNumber);
            vendors.put(source.sourceId, vendorRepository.save(vendor));
        }

        Map<String, List<InvoiceLineRow>> invoiceLinesByInvoice = groupInvoiceLines(plan.invoiceLines);
        Map<String, Invoice> invoices = new HashMap<>();
        for (InvoiceRow source : plan.invoices) {
            Invoice invoice = new Invoice();
            invoice.setCompany(company);
            invoice.setInvoiceNumber(source.invoiceNumber);
            invoice.setCustomer(customers.get(source.customerSourceId));
            invoice.setInvoiceDate(source.invoiceDate);
            invoice.setDueDate(source.dueDate);
            invoice.setStatus(source.status);
            invoice.setSubtotal(source.subtotal);
            invoice.setGstAmount(source.gstAmount);
            invoice.setHstAmount(source.hstAmount);
            invoice.setQstAmount(source.qstAmount);
            invoice.setOtherTaxAmount(source.otherTaxAmount);
            invoice.setTotalAmount(source.totalAmount);
            invoice.setPaidAmount(source.paidAmount);
            invoice.setOpeningPaidAmount(source.paidAmount);
            invoice.setTaxRegime(source.taxRegime);
            invoice.setNotes(source.notes);
            for (InvoiceLineRow sourceLine : invoiceLinesByInvoice.get(source.sourceId)) {
                LineItem line = new LineItem();
                line.setInvoice(invoice);
                line.setDescription(sourceLine.description);
                line.setQuantity(sourceLine.quantity);
                line.setUnitPrice(sourceLine.unitPrice);
                invoice.getLineItems().add(line);
            }
            invoices.put(source.sourceId, invoiceRepository.save(invoice));
        }

        Map<String, List<BillLineRow>> billLinesByBill = groupBillLines(plan.billLines);
        Map<String, Bill> bills = new HashMap<>();
        for (BillRow source : plan.bills) {
            Bill bill = new Bill();
            bill.setCompany(company);
            bill.setBillNumber(source.billNumber);
            bill.setVendor(vendors.get(source.vendorSourceId));
            bill.setBillDate(source.billDate);
            bill.setDueDate(source.dueDate);
            bill.setStatus(source.status);
            bill.setSubtotal(source.subtotal);
            bill.setGstAmount(source.gstAmount);
            bill.setHstAmount(source.hstAmount);
            bill.setQstAmount(source.qstAmount);
            bill.setOtherTaxAmount(source.otherTaxAmount);
            bill.setTotalAmount(source.totalAmount);
            bill.setPaidAmount(source.paidAmount);
            bill.setTaxRegime(source.taxRegime);
            bill.setNotes(source.notes);
            for (BillLineRow sourceLine : billLinesByBill.get(source.sourceId)) {
                BillLineItem line = new BillLineItem();
                line.setBill(bill);
                line.setExpenseAccount(sourceLine.expenseAccountSourceId == null
                    ? null : accounts.get(sourceLine.expenseAccountSourceId));
                line.setDescription(sourceLine.description);
                line.setQuantity(sourceLine.quantity);
                line.setUnitPrice(sourceLine.unitPrice);
                bill.getLineItems().add(line);
            }
            bills.put(source.sourceId, billRepository.save(bill));
        }

        for (PaymentRow source : plan.payments) {
            Payment payment = new Payment();
            payment.setCompany(company);
            payment.setInvoice(invoices.get(source.invoiceSourceId));
            payment.setBankAccount(source.bankAccountSourceId == null
                ? null : accounts.get(source.bankAccountSourceId));
            payment.setArAccount(source.arAccountSourceId == null
                ? null : accounts.get(source.arAccountSourceId));
            payment.setAmount(source.amount);
            payment.setPaymentDate(source.paymentDate);
            payment.setPaymentMethod(source.paymentMethod);
            payment.setStatus(source.status);
            payment.setTransactionId(source.transactionId);
            payment.setNotes(source.notes);
            paymentRepository.save(payment);
            if (isActivePayment(source.status)) {
                Invoice invoice = invoices.get(source.invoiceSourceId);
                invoice.setPaidAmount(invoice.getPaidAmount().add(source.amount));
                invoiceRepository.save(invoice);
            }
        }

        for (BillPaymentRow source : plan.billPayments) {
            BillPayment payment = new BillPayment();
            payment.setCompany(company);
            payment.setBill(bills.get(source.billSourceId));
            payment.setBankAccount(source.bankAccountSourceId == null
                ? null : accounts.get(source.bankAccountSourceId));
            payment.setAmount(source.amount);
            payment.setPaymentDate(source.paymentDate);
            payment.setPaymentMethod(source.paymentMethod);
            payment.setStatus(source.status);
            payment.setTransactionId(source.transactionId);
            payment.setNotes(source.notes);
            billPaymentRepository.save(payment);
            if (isActivePayment(source.status)) {
                Bill bill = bills.get(source.billSourceId);
                bill.setPaidAmount(bill.getPaidAmount().add(source.amount));
                billRepository.save(bill);
            }
        }

        Map<String, CreditNote> creditNotes = plan.version >= VERSION_3
                ? importCreditNotes(plan, company, invoices) : Map.of();
        if (plan.version >= CURRENT_VERSION) {
            importTaxDocumentLines(plan, company, invoices, bills, creditNotes, taxItems);
        }

        Map<String, List<JournalLineRow>> linesByJournal = groupJournalLines(plan.journalLines);
        for (JournalRow source : plan.journals) {
            GeneralJournal journal = new GeneralJournal();
            journal.setCompany(company);
            journal.setJournalNumber(source.journalNumber);
            journal.setJournalDate(source.journalDate);
            journal.setNarrative(source.narrative);
            journal.setReference(source.reference);
            journal.setStatus(source.status);
            journal.setPostedDate(source.postedDate);
            journal.setPostedBy(source.postedBy);
            for (JournalLineRow sourceLine : linesByJournal.get(source.sourceId)) {
                JournalEntry line = new JournalEntry();
                line.setJournal(journal);
                line.setAccount(accounts.get(sourceLine.accountSourceId));
                line.setDebit(sourceLine.debit);
                line.setCredit(sourceLine.credit);
                line.setCleared(sourceLine.cleared);
                line.setDescription(sourceLine.description);
                line.setLineNumber(sourceLine.lineNumber);
                journal.getEntries().add(line);
            }
            journalRepository.save(journal);
            if (source.status == JournalStatus.POSTED || source.status == JournalStatus.REVERSED) {
                for (JournalLineRow sourceLine : linesByJournal.get(source.sourceId)) {
                    GeneralLedger ledger = ledgers.get(sourceLine.accountSourceId);
                    ledger.setDebitBalance(ledger.getDebitBalance().add(sourceLine.debit));
                    ledger.setCreditBalance(ledger.getCreditBalance().add(sourceLine.credit));
                }
            }
        }
        ledgerRepository.saveAll(ledgers.values());
    }

    private Map<String, TaxItem> importTaxSetup(
            MigrationPlan plan, Company company, Map<String, ChartOfAccount> accounts) {
        Map<String, TaxAgency> agencies = new HashMap<>();
        for (TaxAgencyRow source : plan.taxAgencies) {
            TaxAgency agency = new TaxAgency();
            agency.setCompany(company);
            agency.setCode(source.code);
            agency.setName(source.name);
            agency.setAddress(source.address);
            agency.setWebsite(source.website);
            agency.setAccountNumber(source.accountNumber);
            agency.setActive(source.active);
            agencies.put(source.sourceId, taxAgencyRepository.save(agency));
        }

        Map<String, TaxItem> items = new HashMap<>();
        for (TaxItemRow source : plan.taxItems) {
            TaxItem item = new TaxItem();
            item.setCompany(company);
            item.setCode(source.code);
            item.setName(source.name);
            item.setRate(source.rate);
            item.setForSales(source.forSales);
            item.setForPurchases(source.forPurchases);
            item.setSalesReturnLine(source.salesReturnLine);
            item.setPurchaseReturnLine(source.purchaseReturnLine);
            item.setAgency(agencies.get(source.agencySourceId));
            item.setPayableAccount(source.payableAccountSourceId == null
                ? null : accounts.get(source.payableAccountSourceId));
            item.setItcAccount(source.itcAccountSourceId == null
                ? null : accounts.get(source.itcAccountSourceId));
            item.setActive(source.active);
            items.put(source.sourceId, taxItemRepository.save(item));
        }

        Map<String, TaxGroup> groups = new HashMap<>();
        for (TaxGroupRow source : plan.taxGroups) {
            TaxGroup group = new TaxGroup();
            group.setCompany(company);
            group.setCode(source.code);
            group.setName(source.name);
            group.setActive(source.active);
            groups.put(source.sourceId, taxGroupRepository.save(group));
        }
        for (TaxGroupItemRow membership : plan.taxGroupItems) {
            groups.get(membership.taxGroupSourceId).getTaxItems().add(items.get(membership.taxItemSourceId));
        }
        groups.values().forEach(taxGroupRepository::save);

        for (TaxCodeRow source : plan.taxCodes) {
            TaxCode code = new TaxCode();
            code.setCompany(company);
            code.setCode(source.code);
            code.setName(source.name);
            code.setSalesTaxGroup(source.salesGroupSourceId == null
                ? null : groups.get(source.salesGroupSourceId));
            code.setPurchaseTaxGroup(source.purchaseGroupSourceId == null
                ? null : groups.get(source.purchaseGroupSourceId));
            code.setActive(source.active);
            taxCodeRepository.save(code);
        }
        return items;
    }

    private Map<String, CreditNote> importCreditNotes(
            MigrationPlan plan, Company company, Map<String, Invoice> invoices) {
        Map<String, List<CreditNoteLineRow>> linesByNote = groupCreditNoteLines(plan.creditNoteLines);
        Map<String, CreditNote> importedNotes = new HashMap<>();
        for (CreditNoteRow source : plan.creditNotes) {
            CreditNote note = new CreditNote();
            note.setCompany(company);
            note.setInvoice(invoices.get(source.invoiceSourceId));
            note.setCreditNoteNumber(source.creditNoteNumber);
            note.setCreditNoteDate(source.creditNoteDate);
            note.setStatus(source.status);
            note.setReason(source.reason);
            note.setSubtotal(source.subtotal);
            note.setGstAmount(source.gstAmount);
            note.setHstAmount(source.hstAmount);
            note.setQstAmount(source.qstAmount);
            note.setOtherTaxAmount(source.otherTaxAmount);
            note.setTotalAmount(source.totalAmount);
            if (source.status == CreditNoteStatus.ISSUED) {
                note.setIssuedAt(source.creditNoteDate.atStartOfDay());
            }
            for (CreditNoteLineRow sourceLine : linesByNote.get(source.sourceId)) {
                CreditNoteLineItem line = new CreditNoteLineItem();
                line.setCreditNote(note);
                line.setDescription(sourceLine.description);
                line.setLineNumber(sourceLine.lineNumber);
                line.setQuantity(sourceLine.quantity);
                line.setUnitPrice(sourceLine.unitPrice);
                note.getLineItems().add(line);
            }
            importedNotes.put(source.sourceId, creditNoteRepository.save(note));
        }
        return importedNotes;
    }

    private void importTaxDocumentLines(
            MigrationPlan plan,
            Company company,
            Map<String, Invoice> invoices,
            Map<String, Bill> bills,
            Map<String, CreditNote> creditNotes,
            Map<String, TaxItem> taxItems) {
        for (TaxDocumentLineRow source : plan.taxDocumentLines) {
            TaxDocumentLine line = new TaxDocumentLine();
            line.setCompany(company);
            line.setTaxItem(source.taxItemSourceId == null ? null : taxItems.get(source.taxItemSourceId));
            line.setTaxItemCode(source.taxItemCode);
            line.setTaxItemName(source.taxItemName);
            line.setTaxRate(source.taxRate);
            line.setAgencyCode(source.agencyCode);
            line.setAgencyName(source.agencyName);
            line.setPayableAccountNumber(source.payableAccountNumber);
            line.setItcAccountNumber(source.itcAccountNumber);
            line.setSalesReturnLine(source.salesReturnLine);
            line.setPurchaseReturnLine(source.purchaseReturnLine);
            line.setSalesTax(source.salesTax);
            line.setTaxableBase(source.taxableBase);
            line.setTaxAmount(source.taxAmount);
            switch (source.documentType) {
                case "INVOICE" -> line.setInvoice(invoices.get(source.documentSourceId));
                case "BILL" -> line.setBill(bills.get(source.documentSourceId));
                case "CREDIT_NOTE" -> line.setCreditNote(creditNotes.get(source.documentSourceId));
                default -> throw new IllegalStateException("Validated tax document type is unsupported.");
            }
            entityManager.persist(line);
        }
    }

    private boolean isMigrationDomainEmpty(Company company, boolean includeTaxSetup) {
        Long companyId = company.getId();
        boolean accountingDomainEmpty = accountRepository.findAllByCompanyIdOrderByAccountNumberAsc(companyId).isEmpty()
            && customerRepository.findAllByCompanyIdOrderByBusinessNameAsc(companyId).isEmpty()
            && vendorRepository.findAllByCompanyIdOrderByBusinessNameAsc(companyId).isEmpty()
            && invoiceRepository.findAllByCompanyIdOrderByInvoiceNumberDesc(companyId).isEmpty()
            && billRepository.findAllByCompanyIdOrderByBillNumberDesc(companyId).isEmpty()
            && journalRepository.findAllByCompanyId(companyId).isEmpty()
            && ledgerRepository.findAllByCompanyIdOrderByAccountAccountNumberAsc(companyId).isEmpty();
        return accountingDomainEmpty && (!includeTaxSetup
            || taxAgencyRepository.findAllByCompanyIdOrderByCodeAsc(companyId).isEmpty()
                && taxItemRepository.findAllByCompanyIdOrderByCodeAsc(companyId).isEmpty()
                && taxGroupRepository.findAllByCompanyIdOrderByCodeAsc(companyId).isEmpty()
                && taxCodeRepository.findAllByCompanyIdOrderByCodeAsc(companyId).isEmpty());
    }

    private String newToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String sourceId(CsvRecord row, String field, Set<String> seen, Validation validation) {
        String source = identifier(row, field, true, validation);
        if (source != null && !seen.add(source)) {
            validation.error(row.filename, row.lineNumber, "source_id must be unique within its CSV file.");
        }
        return source;
    }

    private String identifier(CsvRecord row, String field, boolean required, Validation validation) {
        String value = required ? requiredText(row, field, 100, validation) : optionalText(row, field, 100, validation);
        if (value != null && !value.matches("[A-Za-z0-9._:-]+")) {
            validation.error(row.filename, row.lineNumber, field + " must contain only letters, digits, dot, underscore, colon, or hyphen.");
            return null;
        }
        return value;
    }

    private String uniqueText(CsvRecord row, String field, int maximumLength, Set<String> values, String label,
                              Validation validation) {
        String value = requiredText(row, field, maximumLength, validation);
        if (value != null && !values.add(value.toLowerCase(Locale.ROOT))) {
            validation.error(row.filename, row.lineNumber, "Duplicate " + label + " in this migration package.");
        }
        return value;
    }

    private String uniqueEmail(CsvRecord row, String field, Set<String> values, Validation validation) {
        String email = requiredText(row, field, 255, validation);
        if (email != null && !email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) {
            validation.error(row.filename, row.lineNumber, "Email address is invalid.");
        }
        if (email != null && !values.add(email.toLowerCase(Locale.ROOT))) {
            validation.error(row.filename, row.lineNumber, "Duplicate email in this migration package.");
        }
        return email;
    }

    private String requiredText(CsvRecord row, String field, int maximumLength, Validation validation) {
        String value = cleanText(row, field, maximumLength, validation);
        if (value == null || value.isEmpty()) {
            validation.error(row.filename, row.lineNumber, field + " is required.");
            return null;
        }
        return value;
    }

    private String optionalText(CsvRecord row, String field, int maximumLength, Validation validation) {
        return cleanText(row, field, maximumLength, validation);
    }

    private String cleanText(CsvRecord row, String field, int maximumLength, Validation validation) {
        String raw = row.values.get(field);
        String value = raw == null ? "" : raw.strip();
        if (value.isEmpty()) {
            return null;
        }
        if (value.length() > maximumLength) {
            validation.error(row.filename, row.lineNumber, field + " exceeds the maximum permitted length.");
            return null;
        }
        if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0 || value.chars().anyMatch(ch -> ch < 0x20)) {
            validation.error(row.filename, row.lineNumber, field + " contains an unsupported control character.");
            return null;
        }
        if ("=+-@".indexOf(value.charAt(0)) >= 0) {
            validation.error(row.filename, row.lineNumber, field + " must not begin with a spreadsheet formula character.");
            return null;
        }
        return value;
    }

    private Boolean boolValue(CsvRecord row, String field, Validation validation) {
        String value = requiredText(row, field, 5, validation);
        if ("true".equals(value)) {
            return true;
        }
        if ("false".equals(value)) {
            return false;
        }
        if (value != null) {
            validation.error(row.filename, row.lineNumber, field + " must be true or false.");
        }
        return null;
    }

    private Integer positiveInteger(CsvRecord row, String field, Validation validation) {
        String value = requiredText(row, field, 10, validation);
        if (value == null || !value.matches("[1-9][0-9]*")) {
            if (value != null) {
                validation.error(row.filename, row.lineNumber, field + " must be a positive integer.");
            }
            return null;
        }
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException ex) {
            validation.error(row.filename, row.lineNumber, field + " is outside the supported range.");
            return null;
        }
    }

    private BigDecimal money(CsvRecord row, String field, Validation validation) {
        String value = requiredText(row, field, 20, validation);
        if (value == null || !value.matches("[0-9]+(?:\\.[0-9]{1,2})?")) {
            if (value != null) {
                validation.error(row.filename, row.lineNumber, field + " must be a non-negative decimal with at most two places.");
            }
            return null;
        }
        BigDecimal number = new BigDecimal(value);
        if (number.precision() - number.scale() > 17) {
            validation.error(row.filename, row.lineNumber, field + " exceeds the supported monetary range.");
            return null;
        }
        return number.setScale(2);
    }

    private BigDecimal rateValue(CsvRecord row, String field, Validation validation) {
        String value = requiredText(row, field, 12, validation);
        if (value == null || !value.matches("[0-9]+(?:\\.[0-9]{1,5})?")) {
            if (value != null) {
                validation.error(row.filename, row.lineNumber,
                    field + " must be a non-negative decimal with at most five places.");
            }
            return null;
        }
        BigDecimal number = new BigDecimal(value);
        if (number.precision() - number.scale() > 2) {
            validation.error(row.filename, row.lineNumber, field + " exceeds the supported tax rate range.");
            return null;
        }
        return number.setScale(5);
    }

    private LocalDate dateValue(CsvRecord row, String field, Validation validation) {
        String value = requiredText(row, field, 10, validation);
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException ex) {
            validation.error(row.filename, row.lineNumber, field + " must be an ISO-8601 date (YYYY-MM-DD).");
            return null;
        }
    }

    private LocalDateTime dateTimeValue(CsvRecord row, String field, Validation validation) {
        String value = optionalText(row, field, 35, validation);
        if (value == null) {
            return null;
        }
        try {
            return LocalDateTime.parse(value);
        } catch (DateTimeParseException ex) {
            validation.error(row.filename, row.lineNumber,
                field + " must be an ISO-8601 local date-time (YYYY-MM-DDTHH:MM:SS).");
            return null;
        }
    }

    private <E extends Enum<E>> E enumValue(CsvRecord row, String field, Class<E> type, Validation validation) {
        String value = requiredText(row, field, 32, validation);
        if (value == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException ex) {
            validation.error(row.filename, row.lineNumber, field + " is not a supported value.");
            return null;
        }
    }

    private <E extends Enum<E>> E optionalEnumValue(CsvRecord row, String field, Class<E> type,
                                                     Validation validation) {
        String value = optionalText(row, field, 40, validation);
        if (value == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException ex) {
            validation.error(row.filename, row.lineNumber, field + " is not a supported value.");
            return null;
        }
    }

    private static boolean sameMoney(BigDecimal first, BigDecimal second) {
        return first != null && second != null && first.compareTo(second) == 0;
    }

    private static BigDecimal sumInvoiceLines(List<InvoiceLineRow> lines) {
        return lines.stream().map(InvoiceLineRow::total).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal sumBillLines(List<BillLineRow> lines) {
        return lines.stream().map(BillLineRow::total).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal sumCreditNoteLines(List<CreditNoteLineRow> lines) {
        return lines.stream().map(CreditNoteLineRow::total).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal prorateTax(BigDecimal sourceTax, BigDecimal creditSubtotal, BigDecimal sourceSubtotal) {
        if (sourceTax == null || sourceSubtotal == null || sourceSubtotal.signum() == 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        return sourceTax.multiply(creditSubtotal).divide(sourceSubtotal, 2, RoundingMode.HALF_UP);
    }

    private static <T extends SourceRow> Set<String> sourceSet(List<T> rows) {
        Set<String> result = new HashSet<>();
        for (T row : rows) {
            result.add(row.sourceId());
        }
        return result;
    }

    private static Map<String, List<InvoiceLineRow>> groupInvoiceLines(List<InvoiceLineRow> rows) {
        Map<String, List<InvoiceLineRow>> grouped = new HashMap<>();
        for (InvoiceLineRow row : rows) {
            grouped.computeIfAbsent(row.invoiceSourceId, ignored -> new ArrayList<>()).add(row);
        }
        grouped.values().forEach(lines -> lines.sort(Comparator.comparingInt(InvoiceLineRow::lineNumber)));
        return grouped;
    }

    private static Map<String, List<BillLineRow>> groupBillLines(List<BillLineRow> rows) {
        Map<String, List<BillLineRow>> grouped = new HashMap<>();
        for (BillLineRow row : rows) {
            grouped.computeIfAbsent(row.billSourceId, ignored -> new ArrayList<>()).add(row);
        }
        grouped.values().forEach(lines -> lines.sort(Comparator.comparingInt(BillLineRow::lineNumber)));
        return grouped;
    }

    private static Map<String, List<CreditNoteLineRow>> groupCreditNoteLines(List<CreditNoteLineRow> rows) {
        Map<String, List<CreditNoteLineRow>> grouped = new HashMap<>();
        for (CreditNoteLineRow row : rows) {
            grouped.computeIfAbsent(row.creditNoteSourceId, ignored -> new ArrayList<>()).add(row);
        }
        grouped.values().forEach(lines -> lines.sort(Comparator.comparingInt(CreditNoteLineRow::lineNumber)));
        return grouped;
    }

    private static Map<String, List<JournalLineRow>> groupJournalLines(List<JournalLineRow> rows) {
        Map<String, List<JournalLineRow>> grouped = new HashMap<>();
        for (JournalLineRow row : rows) {
            grouped.computeIfAbsent(row.journalSourceId, ignored -> new ArrayList<>()).add(row);
        }
        return grouped;
    }

    private record CsvRow(int lineNumber, List<String> values) {
    }

    private record CsvRecord(String filename, int lineNumber, Map<String, String> values) {
    }

    private interface SourceRow {
        String sourceId();
    }

    private record AccountRow(CsvRecord row, String sourceId, String accountNumber, String accountName,
                              AccountType accountType, String description, Boolean active, AccountCategory category,
                              String parentAccountSourceId) implements SourceRow {
    }

    private record CustomerRow(CsvRecord row, String sourceId, String name, String email, String businessName,
                               String address, String city, String province, String postalCode, String country,
                               String businessNumber, String gstNumber) implements SourceRow {
    }

    private record VendorRow(CsvRecord row, String sourceId, String name, String email, String businessName,
                             String address, String city, String province, String postalCode, String country,
                             String businessNumber, String gstNumber, String qstNumber) implements SourceRow {
    }

    private record InvoiceRow(CsvRecord row, String sourceId, String invoiceNumber, String customerSourceId,
                              LocalDate invoiceDate, LocalDate dueDate, InvoiceStatus status, BigDecimal subtotal,
                              BigDecimal gstAmount, BigDecimal hstAmount, BigDecimal qstAmount, BigDecimal totalAmount,
                              BigDecimal paidAmount, String taxRegime, String notes,
                              BigDecimal otherTaxAmount) implements SourceRow {
    }

    private record InvoiceLineRow(CsvRecord row, String sourceId, String invoiceSourceId, Integer lineNumber,
                                  String description, BigDecimal quantity, BigDecimal unitPrice,
                                  BigDecimal total) implements SourceRow {
    }

    private record BillRow(CsvRecord row, String sourceId, String billNumber, String vendorSourceId,
                           LocalDate billDate, LocalDate dueDate, BillStatus status, BigDecimal subtotal,
                           BigDecimal gstAmount, BigDecimal hstAmount, BigDecimal qstAmount, BigDecimal totalAmount,
                           BigDecimal paidAmount, String taxRegime, String notes,
                           BigDecimal otherTaxAmount) implements SourceRow {
    }

    private record BillLineRow(CsvRecord row, String sourceId, String billSourceId, Integer lineNumber,
                               String expenseAccountSourceId, String description, BigDecimal quantity,
                               BigDecimal unitPrice, BigDecimal total) implements SourceRow {
    }

    private record CreditNoteRow(CsvRecord row, String sourceId, String creditNoteNumber, String invoiceSourceId,
                                 LocalDate creditNoteDate, CreditNoteStatus status, String reason,
                                 BigDecimal subtotal, BigDecimal gstAmount, BigDecimal hstAmount,
                                 BigDecimal qstAmount, BigDecimal totalAmount,
                                 BigDecimal otherTaxAmount) implements SourceRow {
    }

    private record CreditNoteLineRow(CsvRecord row, String sourceId, String creditNoteSourceId, Integer lineNumber,
                                     String description, BigDecimal quantity, BigDecimal unitPrice,
                                     BigDecimal total) implements SourceRow {
    }

    private record TaxDocumentLineRow(
            CsvRecord row, String sourceId, String documentType, String documentSourceId,
            String taxItemSourceId, String taxItemCode, String taxItemName, BigDecimal taxRate,
            String agencyCode, String agencyName, String payableAccountNumber, String itcAccountNumber,
            String salesReturnLine, String purchaseReturnLine, Boolean salesTax,
            BigDecimal taxableBase, BigDecimal taxAmount) implements SourceRow {
    }

    private record JournalRow(CsvRecord row, String sourceId, String journalNumber, LocalDate journalDate,
                              String narrative, String reference, JournalStatus status, LocalDateTime postedDate,
                              String postedBy) implements SourceRow {
    }

    private record JournalLineRow(CsvRecord row, String sourceId, String journalSourceId, Integer lineNumber,
                                  String accountSourceId, BigDecimal debit, BigDecimal credit, Boolean cleared,
                                  String description) implements SourceRow {
    }

    private record TaxAgencyRow(CsvRecord row, String sourceId, String code, String name, String address,
                                String website, String accountNumber, Boolean active) implements SourceRow {
    }

    private record TaxItemRow(CsvRecord row, String sourceId, String code, String name, BigDecimal rate,
                              Boolean forSales, Boolean forPurchases, String salesReturnLine,
                              String purchaseReturnLine, String agencySourceId, String payableAccountSourceId,
                              String itcAccountSourceId, Boolean active) implements SourceRow {
    }

    private record TaxGroupRow(CsvRecord row, String sourceId, String code, String name,
                               Boolean active) implements SourceRow {
    }

    private record TaxGroupItemRow(CsvRecord row, String sourceId, String taxGroupSourceId,
                                   String taxItemSourceId) implements SourceRow {
    }

    private record TaxCodeRow(CsvRecord row, String sourceId, String code, String name,
                              String salesGroupSourceId, String purchaseGroupSourceId,
                              Boolean active) implements SourceRow {
    }

    private record PaymentRow(CsvRecord row, String sourceId, String invoiceSourceId, String bankAccountSourceId,
                              String arAccountSourceId, BigDecimal amount, LocalDate paymentDate,
                              PaymentMethod paymentMethod, PaymentStatus status, String transactionId,
                              String notes) implements SourceRow {
    }

    private record BillPaymentRow(CsvRecord row, String sourceId, String billSourceId, String bankAccountSourceId,
                                  BigDecimal amount, LocalDate paymentDate, PaymentMethod paymentMethod,
                                  PaymentStatus status, String transactionId, String notes) implements SourceRow {
    }

    private record MigrationPlan(int version, Map<String, Integer> rowCounts, List<AccountRow> accounts,
                                 List<CustomerRow> customers, List<VendorRow> vendors, List<InvoiceRow> invoices,
                                 List<InvoiceLineRow> invoiceLines, List<BillRow> bills, List<BillLineRow> billLines,
                                 List<JournalRow> journals, List<JournalLineRow> journalLines,
                                 List<TaxAgencyRow> taxAgencies, List<TaxItemRow> taxItems,
                                 List<TaxGroupRow> taxGroups, List<TaxGroupItemRow> taxGroupItems,
                                 List<TaxCodeRow> taxCodes, List<PaymentRow> payments,
                                 List<BillPaymentRow> billPayments, List<CreditNoteRow> creditNotes,
                                 List<CreditNoteLineRow> creditNoteLines,
                                 List<TaxDocumentLineRow> taxDocumentLines) {
        static MigrationPlan empty() {
            return withCounts(Map.of());
        }

        static MigrationPlan withCounts(Map<String, Integer> rowCounts) {
            return new MigrationPlan(VERSION, Map.copyOf(rowCounts), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        }
    }

    private static final class Validation {
        private final List<MigrationValidationError> errors = new ArrayList<>();
        private int findings;

        void error(String filename, int rowNumber, String message) {
            findings++;
            if (errors.size() < MAX_ERRORS) {
                errors.add(new MigrationValidationError(filename, rowNumber, message));
            }
        }

        boolean hasErrors() {
            return findings > 0;
        }

        int size() {
            return findings;
        }
    }
}
