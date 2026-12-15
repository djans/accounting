package com.cogitosum.service;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sqlite.SQLiteDataSource;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabaseSchemaVersionServiceTest {

    private static final String CUSTOMER_PROFILE_COLUMNS = """
            qst_number, company_name, title, first_name, middle_initial, last_name, job_title,
            main_phone, work_phone, mobile_phone, fax, website, secondary_email, cc_email,
            ship_to_address, account_number, payment_terms, billing_rate_level, print_on_cheque_as,
            credit_limit, tax_return_type, tax_reporting_period, tax_period_ending, tax_label,
            sales_tax_registration_number, sales_tax_account_id, purchase_tax_account_id,
            track_sales_tax_separately, track_purchase_tax_separately, tax_on_other_taxes,
            tax_included_on_sales, notes, inactive
            """;
    private static final String VENDOR_PROFILE_COLUMNS = """
            company_name, title, first_name, middle_initial, last_name, job_title,
            main_phone, work_phone, mobile_phone, fax, website, secondary_email, cc_email,
            ship_from_address, account_number, payment_terms, billing_rate_level, print_on_cheque_as,
            credit_limit, tax_agency, tax_return_type, tax_reporting_period, tax_period_ending, tax_label,
            sales_tax_registration_number, sales_tax_account_id, purchase_tax_account_id,
            track_sales_tax_separately, track_purchase_tax_separately, tax_on_other_taxes,
            tax_included_on_expenses, default_expense_account1_id, default_expense_account2_id,
            default_expense_account3_id, vendor_type, custom_fields, inactive
            """;

    private DatabaseSchemaVersionService service;
    private JdbcDataSource dataSource;

    @BeforeEach
    void setUp() throws java.sql.SQLException {
        dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:schema-version-test-" + java.util.UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE invoices (id BIGINT PRIMARY KEY)");
            statement.execute("CREATE TABLE invoice_final_pdfs ("
                    + "invoice_id BIGINT NOT NULL PRIMARY KEY, pdf_data BLOB NOT NULL, created_at TIMESTAMP NOT NULL)");
            statement.execute("CREATE TABLE document_attachments ("
                    + "id BIGINT PRIMARY KEY, company_id BIGINT NOT NULL, invoice_id BIGINT, bill_id BIGINT, "
                    + "filename VARCHAR(255) NOT NULL, content_type VARCHAR(100) NOT NULL, "
                    + "content_length BIGINT NOT NULL, created_at TIMESTAMP NOT NULL)");
            statement.execute("CREATE TABLE document_attachment_contents ("
                    + "attachment_id BIGINT PRIMARY KEY, content BLOB NOT NULL)");
            statement.execute("CREATE TABLE bills (id BIGINT PRIMARY KEY)");
            statement.execute("CREATE TABLE bill_line_items (id BIGINT PRIMARY KEY)");
            statement.execute("CREATE TABLE credit_card_charges (id BIGINT PRIMARY KEY)");
            statement.execute("CREATE TABLE cheque_expenses (id BIGINT PRIMARY KEY)");
            statement.execute("CREATE TABLE tax_items (id BIGINT PRIMARY KEY)");
            statement.execute("CREATE TABLE companies (id BIGINT PRIMARY KEY)");
            statement.execute("CREATE TABLE chart_of_accounts (id BIGINT PRIMARY KEY)");
            statement.execute("CREATE TABLE bank_reconciliation_sessions (id BIGINT PRIMARY KEY)");
            statement.execute("CREATE TABLE bank_reconciliation_report_lines ("
                    + "id BIGINT PRIMARY KEY, session_id BIGINT NOT NULL, journal_entry_id BIGINT NOT NULL, "
                    + "transaction_type VARCHAR(32) NOT NULL, transaction_date DATE NOT NULL, "
                    + "document_number VARCHAR(100), name VARCHAR(255), description VARCHAR(500), "
                    + "amount DECIMAL(19,2) NOT NULL, "
                    + "CONSTRAINT uk_bank_reconciliation_report_journal_entry UNIQUE (journal_entry_id))");
            statement.execute("CREATE TABLE general_journals (id BIGINT PRIMARY KEY, journal_number VARCHAR(255))");
            statement.execute("CREATE TABLE fiscal_years ("
                    + "id BIGINT PRIMARY KEY, company_id BIGINT NOT NULL, label VARCHAR(255) NOT NULL, "
                    + "start_date DATE NOT NULL, end_date DATE NOT NULL, status VARCHAR(32) NOT NULL, "
                    + "closing_journal_id BIGINT, closed_date DATE, closed_by VARCHAR(500), "
                    + "net_income DECIMAL(19,2), created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL)");
            statement.execute("CREATE TABLE tax_filing_periods ("
                    + "id BIGINT PRIMARY KEY, company_id BIGINT, status VARCHAR(32), net_owing DECIMAL(19,2), "
                    + "paid_date DATE, payment_journal_id BIGINT)");
            statement.execute("CREATE TABLE bank_transactions (id BIGINT PRIMARY KEY, company_id BIGINT)");
            statement.execute("CREATE TABLE journal_entries (id BIGINT PRIMARY KEY)");
            statement.execute("CREATE TABLE payments (id BIGINT PRIMARY KEY)");
            statement.execute("CREATE TABLE app_users (id BIGINT PRIMARY KEY, role VARCHAR(32) NOT NULL)");
            statement.execute("CREATE TABLE user_company_memberships ("
                + "user_id BIGINT NOT NULL, company_id BIGINT NOT NULL, PRIMARY KEY (user_id, company_id))");
            createLegacyCustomers(statement);
            createLegacyVendors(statement);
        }
        service = new DatabaseSchemaVersionService(dataSource);
    }

    @Test
    void missingLedgerUsesBaselineAndListsAllKnownVersions() {
        DatabaseSchemaVersionService.Status status = service.getStatus();

        assertEquals("1.0.0", status.currentVersion());
        assertEquals("1.28.0", status.latestVersion());
        assertTrue(status.updateAvailable());
        assertEquals(29, status.versions().size());
        assertTrue(status.requiresBackup());
        assertEquals("1.1.0", status.pendingMigrations().get(0).version().toString());
    }

    @Test
    void appliesEveryPendingMigrationAndAdvancesLedger() throws java.sql.SQLException {
        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            statement.execute("INSERT INTO companies (id) VALUES (900)");
            statement.execute("INSERT INTO invoices (id) VALUES (900)");
            byte[] attachmentBytes = "legacy attachment content".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            byte[] finalPdfBytes = "legacy final PDF content".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            try (var attachment = connection.prepareStatement("""
                    INSERT INTO document_attachments
                        (id, company_id, invoice_id, filename, content_type, content_length, created_at)
                    VALUES (900, 900, 900, 'legacy.pdf', 'application/pdf', ?, CURRENT_TIMESTAMP)
                    """);
                 var attachmentContent = connection.prepareStatement(
                         "INSERT INTO document_attachment_contents (attachment_id, content) VALUES (900, ?)")) {
                attachment.setLong(1, attachmentBytes.length);
                attachment.executeUpdate();
                attachmentContent.setBytes(1, attachmentBytes);
                attachmentContent.executeUpdate();
            }
            try (var finalPdf = connection.prepareStatement(
                    "INSERT INTO invoice_final_pdfs (invoice_id, pdf_data, created_at) VALUES (900, ?, CURRENT_TIMESTAMP)")) {
                finalPdf.setBytes(1, finalPdfBytes);
                finalPdf.executeUpdate();
            }
            statement.execute("""
                    INSERT INTO fiscal_years (
                        id, company_id, label, start_date, end_date, status, closing_journal_id,
                        closed_date, closed_by, net_income, created_at, updated_at)
                    VALUES (900, 900, 'Legacy closed year', DATE '2025-01-01', DATE '2025-12-31',
                            'CLOSED', NULL, DATE '2026-01-03', 'legacy-closer', 125.50,
                            TIMESTAMP '2025-01-01 00:00:00', TIMESTAMP '2026-01-03 12:00:00')
                    """);
        }

        DatabaseSchemaVersionService.Status status = service.applyPendingMigrations();

        assertEquals("1.28.0", status.currentVersion());
        assertTrue(status.upToDate());
        assertFalse(status.updateAvailable());
        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            statement.executeQuery("SELECT vendor_document_reference FROM bills");
            statement.executeQuery("SELECT vendor_document_reference FROM credit_card_charges");
            statement.executeQuery("SELECT statement_reference, journal_id FROM card_liability_settlements");
            statement.executeQuery("SELECT order_number, vendor_id, status FROM purchase_orders");
            statement.executeQuery("SELECT quantity, unit_price, line_total FROM purchase_order_lines");
            statement.executeQuery("SELECT tax_item_code, tax_rate, tax_amount FROM purchase_order_tax_lines");
            statement.executeQuery("SELECT receipt_date, reference, status FROM purchase_order_receipts");
            statement.executeQuery("SELECT quantity, received_amount FROM purchase_order_receipt_lines");
            statement.executeQuery("SELECT tax_rate_snapshot, tax_for_sales_snapshot, "
                    + "tax_for_purchases_snapshot, tax_sales_return_line_snapshot, "
                    + "tax_purchase_return_line_snapshot, tax_agency_snapshot_id, "
                    + "tax_payable_account_snapshot_id, tax_itc_account_snapshot_id FROM journal_entries");
            statement.executeQuery("SELECT bill_id, bill_line_item_id, quantity, total_amount "
                    + "FROM purchase_order_bill_allocations");
            statement.executeQuery("SELECT period_id, type, amount, settlement_date, journal_id, posted_by "
                    + "FROM tax_filing_settlements");
            statement.executeQuery("SELECT bank_statement_account_id_hash FROM chart_of_accounts");
            statement.executeQuery("SELECT status, reopen_state_captured, reopened_at, reopened_by, reopen_reason "
                    + "FROM bank_reconciliation_sessions");
            statement.executeQuery("SELECT statement_transaction_id, statement_transaction_date, "
                    + "statement_description, statement_reference, statement_fit_id, statement_source_hash, "
                    + "statement_amount, source_document_type, source_document_id, source_status_before "
                    + "FROM bank_reconciliation_report_lines");
            try (var audit = statement.executeQuery("""
                    SELECT company_id, fiscal_year_id, event_type, event_date, actor,
                           fiscal_year_label, fiscal_year_start_date, fiscal_year_end_date,
                           net_income, journal_number
                    FROM fiscal_year_audit_events WHERE fiscal_year_id = 900
                    """)) {
                assertTrue(audit.next());
                assertEquals(900L, audit.getLong("company_id"));
                assertEquals("CLOSED", audit.getString("event_type"));
                assertEquals("legacy-closer", audit.getString("actor"));
                assertEquals("Legacy closed year", audit.getString("fiscal_year_label"));
                assertEquals(125.50, audit.getBigDecimal("net_income").doubleValue(), 0.001);
                assertFalse(audit.next());
            }
        }
        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            statement.executeQuery("SELECT tax_regime FROM invoices");
            statement.executeQuery("SELECT cancellation_reason, cancelled_at FROM invoices");
            statement.executeQuery("SELECT cancellation_reason, cancelled_at FROM bills");
            statement.executeQuery("SELECT logo_data, logo_content_type FROM companies");
            statement.executeQuery("SELECT id, company_id, template_data FROM invoice_templates");
            statement.executeQuery("SELECT invoice_id, pdf_data, pdf_sha256, created_by, created_at "
                    + "FROM invoice_final_pdfs");
            statement.executeQuery("SELECT company_id, event_type, target_type, invoice_id, bill_id, "
                    + "content_sha256, occurred_at, actor FROM document_audit_events");
            statement.executeQuery("SELECT token_hash, requested_by, company_id, expires_at_epoch, encrypted_package "
                    + "FROM migration_import_previews");
            try (var hashes = statement.executeQuery("""
                    SELECT attachment.content_sha256 AS attachment_hash,
                           final_pdf.pdf_sha256 AS pdf_hash
                    FROM document_attachments attachment
                    JOIN invoice_final_pdfs final_pdf ON final_pdf.invoice_id = attachment.invoice_id
                    WHERE attachment.id = 900
                    """)) {
                assertTrue(hashes.next());
                assertEquals(DocumentAuditService.sha256(
                        "legacy attachment content".getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                        hashes.getString("attachment_hash"));
                assertEquals(DocumentAuditService.sha256(
                        "legacy final PDF content".getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                        hashes.getString("pdf_hash"));
            }
            statement.executeQuery("SELECT fit_id, suggested_category_id, categorization_rule_id, category_reviewed "
                    + "FROM bank_transactions");
            statement.executeQuery("SELECT matched_journal_entry_id FROM bank_transactions");
            statement.executeQuery("SELECT match_text FROM bank_categorization_rules");
            statement.executeQuery("SELECT credit_note_number, invoice_id, status FROM credit_notes");
            statement.executeQuery("SELECT description, quantity, unit_price FROM credit_note_line_items");
            statement.executeQuery("SELECT amount, refund_date, bank_account_id FROM credit_note_refunds");
            statement.executeQuery("SELECT amount, allocation_date, reversal_date, reversal_reason, "
                    + "target_invoice_id FROM credit_note_allocations");
            statement.executeQuery("SELECT ar_account_id FROM payments");
            statement.executeQuery("SELECT company_id, name, account_number, currency, institution_type "
                    + "FROM investment_institutions");
            statement.executeQuery("SELECT institution_id, snapshot_date, snapshot_source "
                    + "FROM investment_snapshots");
            statement.executeQuery("SELECT snapshot_id, symbol, quantity, market_value FROM investment_positions");
            statement.executeQuery("SELECT from_institution_id, to_institution_id, transfer_date, amount "
                    + "FROM investment_transfers");
            statement.executeQuery("SELECT quote_number, quote_date, valid_until, converted_invoice_id FROM sales_quotes");
            statement.executeQuery("SELECT quote_id, line_number, description, unit_price FROM sales_quote_lines");
            statement.executeQuery("SELECT quote_id, tax_item_code, tax_rate, sales_return_line, tax_amount "
                    + "FROM sales_quote_tax_lines");
            statement.executeQuery("SELECT credited_amount FROM bills");
            statement.executeQuery("SELECT credit_number, source_bill_id, status, total_amount "
                    + "FROM supplier_credit_notes");
            statement.executeQuery("SELECT source_bill_line_id, net_amount FROM supplier_credit_lines");
            statement.executeQuery("SELECT tax_item_code, agency_code, payable_account_number, "
                    + "itc_account_number, tax_amount "
                    + "FROM supplier_credit_tax_lines");
            statement.executeQuery("SELECT credit_note_id, target_bill_id, amount "
                    + "FROM supplier_credit_allocations");
            statement.executeQuery("SELECT credit_note_id, bank_account_id, amount, journal_id "
                    + "FROM supplier_credit_refunds");
            try (var customer = statement.executeQuery(
                    "SELECT " + CUSTOMER_PROFILE_COLUMNS + ", business_name, account_number "
                            + "FROM customers WHERE id = 1")) {
                assertTrue(customer.next());
                assertEquals("Existing Customer Inc.", customer.getString("business_name"));
                assertEquals("legacy-account", customer.getString("account_number"));
                assertFalse(customer.getBoolean("track_sales_tax_separately"));
                assertFalse(customer.getBoolean("track_purchase_tax_separately"));
                assertFalse(customer.getBoolean("tax_on_other_taxes"));
                assertFalse(customer.getBoolean("tax_included_on_sales"));
                assertFalse(customer.getBoolean("inactive"));
            }
            try (var vendor = statement.executeQuery(
                    "SELECT " + VENDOR_PROFILE_COLUMNS + ", business_name FROM vendors WHERE id = 1")) {
                assertTrue(vendor.next());
                assertEquals("Existing Vendor Ltd.", vendor.getString("business_name"));
                assertFalse(vendor.getBoolean("tax_agency"));
                assertFalse(vendor.getBoolean("track_sales_tax_separately"));
                assertFalse(vendor.getBoolean("track_purchase_tax_separately"));
                assertFalse(vendor.getBoolean("tax_on_other_taxes"));
                assertFalse(vendor.getBoolean("tax_included_on_expenses"));
                assertFalse(vendor.getBoolean("inactive"));
            }
        } catch (java.sql.SQLException exception) {
            throw new AssertionError(exception);
        }
    }

    @Test
    void preservesExistingTaxProvincesWhenApplyingTheQuebecDefaultMigration() throws java.sql.SQLException {
        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            statement.execute("ALTER TABLE companies ADD COLUMN default_tax_province VARCHAR(2) NOT NULL DEFAULT 'ON'");
            statement.execute("INSERT INTO companies (id, default_tax_province) "
                    + "VALUES (10, 'ON'), (11, 'QC'), (12, 'BC')");
        }

        service.applyPendingMigrations();

        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement();
             var results = statement.executeQuery(
                     "SELECT default_tax_province FROM companies ORDER BY id")) {
            assertTrue(results.next());
            assertEquals("ON", results.getString(1));
            assertTrue(results.next());
            assertEquals("QC", results.getString(1));
            assertTrue(results.next());
            assertEquals("BC", results.getString(1));
        }
    }

    @Test
    void ensuresCompanyColumnsAreAvailableBeforeAuthenticationWithoutAdvancingTheLedger() throws Exception {
        service.ensureCompanyProfileColumnsBeforeAuthentication();

        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            statement.executeQuery("SELECT logo_data, logo_content_type FROM companies");
            statement.executeQuery("SELECT cancellation_reason, cancelled_at FROM invoices");
            statement.executeQuery("SELECT cancellation_reason, cancelled_at FROM bills");
        }
        assertEquals("1.0.0", service.getStatus().currentVersion());
    }

    @Test
    void recognizesInvoiceTaxRegimeAlreadyPresentInFreshSchema() throws java.sql.SQLException {
        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            statement.execute("ALTER TABLE invoices ADD tax_regime VARCHAR(30)");
            statement.execute("ALTER TABLE app_users ADD short_id VARCHAR(7)");
            statement.execute("ALTER TABLE user_company_memberships "
                    + "ADD role VARCHAR(32) NOT NULL DEFAULT 'AUDITOR'");
            statement.execute("CREATE UNIQUE INDEX uk_app_users_short_id ON app_users (short_id)");
        }

        DatabaseSchemaVersionService.Status status = service.applyPendingMigrations();

        assertEquals("1.28.0", status.currentVersion());
        assertTrue(status.upToDate());
    }

    @Test
    void appliesInvoiceTaxRegimeMigrationOnSqliteWithManyCustomTables() throws Exception {
        Path database = Files.createTempFile("schema-version-test-", ".sqlite");
        try {
            SQLiteDataSource sqliteDataSource = new SQLiteDataSource();
            sqliteDataSource.setUrl("jdbc:sqlite:" + database);
            try (var connection = sqliteDataSource.getConnection();
                 var statement = connection.createStatement()) {
                statement.execute("CREATE TABLE invoices (id INTEGER PRIMARY KEY, "
                        + "invoice_date DATE, due_date DATE)");
                statement.execute("CREATE TABLE bills (id INTEGER PRIMARY KEY)");
                statement.execute("CREATE TABLE credit_card_charges (id INTEGER PRIMARY KEY)");
                statement.execute("CREATE TABLE cheque_expenses (id INTEGER PRIMARY KEY)");
                statement.execute("CREATE TABLE tax_items (id INTEGER PRIMARY KEY)");
                statement.execute("CREATE TABLE companies (id INTEGER PRIMARY KEY)");
                statement.execute("CREATE TABLE chart_of_accounts (id INTEGER PRIMARY KEY)");
                statement.execute("CREATE TABLE bank_reconciliation_sessions (id INTEGER PRIMARY KEY)");
                statement.execute("""
                        CREATE TABLE bank_reconciliation_report_lines (
                            id INTEGER PRIMARY KEY,
                            session_id BIGINT NOT NULL,
                            journal_entry_id BIGINT NOT NULL,
                            transaction_type VARCHAR(32) NOT NULL,
                            transaction_date DATE NOT NULL,
                            document_number VARCHAR(100),
                            name VARCHAR(255),
                            description VARCHAR(500),
                            amount DECIMAL(19,2) NOT NULL,
                            custom_reference VARCHAR(30),
                            CONSTRAINT uk_bank_reconciliation_report_journal_entry UNIQUE (journal_entry_id),
                            FOREIGN KEY (session_id) REFERENCES bank_reconciliation_sessions (id)
                        )
                        """);
                statement.execute("CREATE INDEX custom_idx_report_amount "
                        + "ON bank_reconciliation_report_lines (amount)");
                statement.execute("INSERT INTO bank_reconciliation_sessions (id) VALUES (1)");
                statement.execute("INSERT INTO bank_reconciliation_report_lines "
                        + "(id, session_id, journal_entry_id, transaction_type, transaction_date, amount, custom_reference) "
                        + "VALUES (101, 1, 9001, 'PAYMENT', '2026-10-10', 25.00, 'legacy')");
                statement.execute("CREATE TABLE general_journals ("
                        + "id INTEGER PRIMARY KEY, journal_number VARCHAR(255))");
                statement.execute("CREATE TABLE fiscal_years ("
                        + "id INTEGER PRIMARY KEY, company_id BIGINT NOT NULL, label VARCHAR(255) NOT NULL, "
                        + "start_date DATE NOT NULL, end_date DATE NOT NULL, status VARCHAR(32) NOT NULL, "
                        + "closing_journal_id BIGINT, closed_date DATE, closed_by VARCHAR(500), "
                        + "net_income DECIMAL(19,2), created_at DATETIME NOT NULL, updated_at DATETIME NOT NULL)");
                statement.execute("CREATE TABLE tax_filing_periods ("
                        + "id INTEGER PRIMARY KEY, company_id BIGINT, status VARCHAR(32), "
                        + "net_owing DECIMAL(19,2), paid_date DATE, payment_journal_id BIGINT)");
                statement.execute("CREATE TABLE bank_transactions (id INTEGER PRIMARY KEY, company_id BIGINT)");
                statement.execute("CREATE TABLE journal_entries (id INTEGER PRIMARY KEY)");
                statement.execute("CREATE TABLE payments (id INTEGER PRIMARY KEY)");
                statement.execute("CREATE TABLE app_users (id INTEGER PRIMARY KEY, role VARCHAR(32) NOT NULL)");
                statement.execute("CREATE TABLE user_company_memberships ("
                    + "user_id INTEGER NOT NULL, company_id INTEGER NOT NULL, PRIMARY KEY (user_id, company_id))");
                createLegacyCustomers(statement);
                createLegacyVendors(statement);
                for (int index = 0; index < 510; index++) {
                    statement.execute("CREATE TABLE custom_table_" + index + " (id INTEGER PRIMARY KEY)");
                }
                statement.execute("INSERT INTO custom_table_0 (id) VALUES (42)");
                statement.execute("""
                        INSERT INTO invoices (id, invoice_date, due_date)
                        VALUES (1, '2026-09-30T04:00:00.000Z', '2026-10-15T04:00:00.000Z')
                        """);
            }

            DatabaseSchemaVersionService sqliteService = new DatabaseSchemaVersionService(sqliteDataSource);
            DatabaseSchemaVersionService.Status status = sqliteService.applyPendingMigrations();

            assertEquals("1.28.0", status.currentVersion());
            assertTrue(status.upToDate());
            try (var connection = sqliteDataSource.getConnection();
                 var statement = connection.createStatement()) {
                statement.executeQuery("SELECT tax_regime FROM invoices");
                statement.executeQuery("SELECT cancellation_reason, cancelled_at FROM invoices");
                statement.executeQuery("SELECT cancellation_reason, cancelled_at FROM bills");
                statement.executeQuery("SELECT logo_data, logo_content_type FROM companies");
                statement.executeQuery("SELECT id, company_id, template_data FROM invoice_templates");
                statement.executeQuery("SELECT invoice_id, pdf_data, pdf_sha256, created_by, created_at "
                        + "FROM invoice_final_pdfs");
                statement.executeQuery("SELECT company_id, event_type, target_type, invoice_id, bill_id, "
                        + "content_sha256, occurred_at, actor FROM document_audit_events");
                statement.executeQuery("SELECT token_hash, requested_by, company_id, expires_at_epoch, encrypted_package "
                        + "FROM migration_import_previews");
                statement.executeQuery("SELECT fit_id, suggested_category_id, categorization_rule_id, category_reviewed "
                        + "FROM bank_transactions");
                statement.executeQuery("SELECT matched_journal_entry_id FROM bank_transactions");
                statement.executeQuery("SELECT tax_rate_snapshot, tax_for_sales_snapshot, "
                        + "tax_for_purchases_snapshot, tax_sales_return_line_snapshot, "
                        + "tax_purchase_return_line_snapshot, tax_agency_snapshot_id, "
                        + "tax_payable_account_snapshot_id, tax_itc_account_snapshot_id FROM journal_entries");
                statement.executeQuery("SELECT credit_note_number, invoice_id, status FROM credit_notes");
                statement.executeQuery("SELECT description, quantity, unit_price FROM credit_note_line_items");
                statement.executeQuery("SELECT ar_account_id FROM payments");
                statement.executeQuery("SELECT company_id, name, account_number, currency, institution_type "
                        + "FROM investment_institutions");
                statement.executeQuery("SELECT institution_id, snapshot_date, snapshot_source "
                        + "FROM investment_snapshots");
                statement.executeQuery("SELECT snapshot_id, symbol, quantity, market_value "
                        + "FROM investment_positions");
                statement.executeQuery("SELECT from_institution_id, to_institution_id, transfer_date, amount "
                        + "FROM investment_transfers");
                statement.executeQuery("SELECT period_id, type, amount, settlement_date, journal_id, posted_by "
                        + "FROM tax_filing_settlements");
                try (var report = statement.executeQuery(
                        "SELECT session_id, journal_entry_id, custom_reference, statement_transaction_id "
                                + "FROM bank_reconciliation_report_lines WHERE id = 101")) {
                    assertTrue(report.next());
                    assertEquals(1, report.getInt("session_id"));
                    assertEquals(9001, report.getInt("journal_entry_id"));
                    assertEquals("legacy", report.getString("custom_reference"));
                    assertNull(report.getObject("statement_transaction_id"));
                }
                statement.execute("INSERT INTO bank_reconciliation_sessions (id) VALUES (2)");
                statement.execute("INSERT INTO bank_reconciliation_report_lines "
                        + "(id, session_id, journal_entry_id, transaction_type, transaction_date, amount) "
                        + "VALUES (102, 2, 9001, 'PAYMENT', '2026-10-11', 25.00)");
                assertThrows(java.sql.SQLException.class, () -> statement.execute(
                        "INSERT INTO bank_reconciliation_report_lines "
                                + "(id, session_id, journal_entry_id, transaction_type, transaction_date, amount) "
                                + "VALUES (103, 2, 9001, 'PAYMENT', '2026-10-12', 25.00)"));
                try (var indexes = statement.executeQuery("PRAGMA index_list(bank_reconciliation_report_lines)")) {
                    boolean customIndexPreserved = false;
                    while (indexes.next()) {
                        customIndexPreserved |= "custom_idx_report_amount".equals(indexes.getString("name"));
                    }
                    assertTrue(customIndexPreserved);
                }
                statement.executeQuery("SELECT quote_number, quote_date, valid_until, converted_invoice_id FROM sales_quotes");
                statement.executeQuery("SELECT quote_id, line_number, description, unit_price FROM sales_quote_lines");
                statement.executeQuery("SELECT quote_id, tax_item_code, tax_rate, sales_return_line, tax_amount "
                        + "FROM sales_quote_tax_lines");
                statement.executeQuery("SELECT order_number, vendor_id, status FROM purchase_orders");
                statement.executeQuery("SELECT quantity, unit_price, line_total FROM purchase_order_lines");
                statement.executeQuery("SELECT tax_item_code, tax_rate, tax_amount FROM purchase_order_tax_lines");
                statement.executeQuery("SELECT receipt_date, reference, status FROM purchase_order_receipts");
                statement.executeQuery("SELECT quantity, received_amount FROM purchase_order_receipt_lines");
                statement.executeQuery("SELECT bill_id, bill_line_item_id, quantity, total_amount "
                        + "FROM purchase_order_bill_allocations");
                try (var customer = statement.executeQuery(
                        "SELECT " + CUSTOMER_PROFILE_COLUMNS + ", business_name, account_number "
                                + "FROM customers WHERE id = 1")) {
                    assertTrue(customer.next());
                    assertEquals("Existing Customer Inc.", customer.getString("business_name"));
                    assertEquals("legacy-account", customer.getString("account_number"));
                    assertFalse(customer.getBoolean("track_sales_tax_separately"));
                    assertFalse(customer.getBoolean("track_purchase_tax_separately"));
                    assertFalse(customer.getBoolean("tax_on_other_taxes"));
                    assertFalse(customer.getBoolean("tax_included_on_sales"));
                    assertFalse(customer.getBoolean("inactive"));
                }
                try (var vendor = statement.executeQuery(
                        "SELECT " + VENDOR_PROFILE_COLUMNS + ", business_name FROM vendors WHERE id = 1")) {
                    assertTrue(vendor.next());
                    assertEquals("Existing Vendor Ltd.", vendor.getString("business_name"));
                    assertFalse(vendor.getBoolean("tax_agency"));
                    assertFalse(vendor.getBoolean("track_sales_tax_separately"));
                    assertFalse(vendor.getBoolean("track_purchase_tax_separately"));
                    assertFalse(vendor.getBoolean("tax_on_other_taxes"));
                    assertFalse(vendor.getBoolean("tax_included_on_expenses"));
                    assertFalse(vendor.getBoolean("inactive"));
                }
                try (var invoice = statement.executeQuery(
                        "SELECT invoice_date, due_date, typeof(invoice_date) AS invoice_date_type "
                                + "FROM invoices WHERE id = 1")) {
                    assertTrue(invoice.next());
                    assertEquals(java.sql.Date.valueOf("2026-09-30"), invoice.getDate("invoice_date"));
                    assertEquals(java.sql.Date.valueOf("2026-10-15"), invoice.getDate("due_date"));
                    assertEquals("integer", invoice.getString("invoice_date_type"));
                }
                statement.execute("INSERT INTO companies (id) VALUES (1)");
                statement.execute("""
                        INSERT INTO investment_institutions
                            (id, company_id, name, account_number, currency, institution_type, created_at)
                        VALUES (11, 1, 'Broker A', 'A-11', 'CAD', 'BROKERAGE', CURRENT_TIMESTAMP),
                               (12, 1, 'Broker B', 'B-12', 'CAD', 'BROKERAGE', CURRENT_TIMESTAMP)
                        """);
                try (var snapshotInsert = connection.prepareStatement("""
                        INSERT INTO investment_snapshots
                            (id, company_id, institution_id, snapshot_date, snapshot_source, created_at)
                        VALUES (21, 1, 11, ?, 'CSV', CURRENT_TIMESTAMP)
                        """)) {
                    snapshotInsert.setDate(1, java.sql.Date.valueOf("2026-10-18"));
                    snapshotInsert.executeUpdate();
                }
                try (var transferInsert = connection.prepareStatement("""
                        INSERT INTO investment_transfers
                            (id, company_id, from_institution_id, to_institution_id, amount,
                             transfer_date, created_at)
                        VALUES (31, 1, 11, 12, 100.00, ?, CURRENT_TIMESTAMP)
                        """)) {
                    transferInsert.setDate(1, java.sql.Date.valueOf("2026-10-19"));
                    transferInsert.executeUpdate();
                }
                try (var snapshot = statement.executeQuery(
                        "SELECT snapshot_date, typeof(snapshot_date) AS date_type "
                                + "FROM investment_snapshots WHERE id = 21")) {
                    assertTrue(snapshot.next());
                    assertEquals(java.sql.Date.valueOf("2026-10-18"), snapshot.getDate("snapshot_date"));
                    assertEquals("integer", snapshot.getString("date_type"));
                }
                try (var transfer = statement.executeQuery(
                        "SELECT transfer_date, typeof(transfer_date) AS date_type "
                                + "FROM investment_transfers WHERE id = 31")) {
                    assertTrue(transfer.next());
                    assertEquals(java.sql.Date.valueOf("2026-10-19"), transfer.getDate("transfer_date"));
                    assertEquals("integer", transfer.getString("date_type"));
                }
                    try (var customData = statement.executeQuery("SELECT id FROM custom_table_0")) {
                        assertTrue(customData.next());
                        assertEquals(42, customData.getInt("id"));
                    }
                    try (var range = connection.prepareStatement(
                        "SELECT COUNT(*) FROM invoices WHERE invoice_date BETWEEN ? AND ?")) {
                    range.setDate(1, java.sql.Date.valueOf("2026-01-01"));
                    range.setDate(2, java.sql.Date.valueOf("2026-10-16"));
                    try (var results = range.executeQuery()) {
                        assertTrue(results.next());
                        assertEquals(1, results.getInt(1));
                    }
                }
                try (var range = connection.prepareStatement(
                        "SELECT COUNT(*) FROM investment_snapshots WHERE snapshot_date BETWEEN ? AND ?")) {
                    range.setDate(1, java.sql.Date.valueOf("2026-01-01"));
                    range.setDate(2, java.sql.Date.valueOf("2026-10-31"));
                    try (var results = range.executeQuery()) {
                        assertTrue(results.next());
                        assertEquals(1, results.getInt(1));
                    }
                }
            }
        } finally {
            Files.deleteIfExists(database);
        }
    }

    @Test
    void migratesLegacyAccountRolesIntoEachCompanyMembership() throws java.sql.SQLException {
        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            statement.execute("INSERT INTO app_users (id, role) VALUES (1, 'ADMIN'), (2, 'VIEWER')");
            statement.execute("INSERT INTO user_company_memberships (user_id, company_id) "
                + "VALUES (1, 10), (2, 10)");
        }

        DatabaseSchemaVersionService.Status status = service.applyPendingMigrations();

        assertEquals("1.28.0", status.currentVersion());
        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement();
             var results = statement.executeQuery(
                 "SELECT role FROM user_company_memberships ORDER BY user_id")) {
            results.next();
            assertEquals("ADMIN", results.getString(1));
            results.next();
            assertEquals("AUDITOR", results.getString(1));
        }
        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            statement.executeQuery("SELECT short_id FROM app_users");
        }
    }

    @Test
    void completesAPartiallyAppliedCompanyRoleMigration() throws java.sql.SQLException {
        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            statement.execute("ALTER TABLE user_company_memberships "
                    + "ADD role VARCHAR(32) NOT NULL DEFAULT 'AUDITOR'");
            statement.execute("INSERT INTO app_users (id, role) VALUES (1, 'ADMIN')");
            statement.execute("INSERT INTO user_company_memberships (user_id, company_id) VALUES (1, 10)");
        }

        DatabaseSchemaVersionService.Status status = service.applyPendingMigrations();

        assertEquals("1.28.0", status.currentVersion());
        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement();
             var results = statement.executeQuery(
                 "SELECT role FROM user_company_memberships WHERE user_id = 1")) {
            results.next();
            assertEquals("ADMIN", results.getString(1));
        }
        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            statement.executeQuery("SELECT short_id FROM app_users");
        }
    }

    @Test
    void blocksVersionsOutsideTheKnownMigrationHistory() {
        service.applyPendingMigrations();
        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE schema_version_history SET version = '2.0.0'");
        } catch (java.sql.SQLException exception) {
            throw new AssertionError(exception);
        }

        DatabaseSchemaVersionService.Status status = service.getStatus();

        assertFalse(status.migrationPossible());
        assertFalse(status.upToDate());
        assertTrue(status.issue().contains("not in this application's migration history"));
        assertTrue(status.versions().stream().anyMatch(version -> version.version().equals("2.0.0")));
    }

    private static void createLegacyCustomers(java.sql.Statement statement) throws java.sql.SQLException {
        statement.execute("""
                CREATE TABLE customers (
                    id BIGINT PRIMARY KEY, company_id BIGINT NOT NULL, name VARCHAR(255) NOT NULL,
                    email VARCHAR(255) NOT NULL, business_name VARCHAR(255) NOT NULL,
                    address VARCHAR(255) NOT NULL, city VARCHAR(255) NOT NULL, province VARCHAR(255) NOT NULL,
                    postal_code VARCHAR(255) NOT NULL, country VARCHAR(255) NOT NULL,
                    business_number VARCHAR(255), gst_number VARCHAR(255), account_number VARCHAR(255),
                    created_at DATETIME NOT NULL, updated_at DATETIME NOT NULL
                )
                """);
        statement.execute("""
                INSERT INTO customers (
                    id, company_id, name, email, business_name, address, city, province,
                    postal_code, country, account_number, created_at, updated_at
                ) VALUES (
                    1, 1, 'Existing Customer', 'customer@example.test', 'Existing Customer Inc.',
                    '1 Main Street', 'Toronto', 'ON', 'M5H 2N2', 'Canada', 'legacy-account',
                    CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
                )
                """);
    }

    private static void createLegacyVendors(java.sql.Statement statement) throws java.sql.SQLException {
        statement.execute("""
                CREATE TABLE vendors (
                    id BIGINT PRIMARY KEY, company_id BIGINT NOT NULL, name VARCHAR(255) NOT NULL,
                    email VARCHAR(255) NOT NULL, business_name VARCHAR(255) NOT NULL,
                    address VARCHAR(255) NOT NULL, city VARCHAR(255) NOT NULL, province VARCHAR(255) NOT NULL,
                    postal_code VARCHAR(255) NOT NULL, country VARCHAR(255) NOT NULL,
                    business_number VARCHAR(255), gst_number VARCHAR(255), qst_number VARCHAR(255),
                    account_number VARCHAR(255), created_at DATETIME NOT NULL, updated_at DATETIME NOT NULL
                )
                """);
        statement.execute("""
                INSERT INTO vendors (
                    id, company_id, name, email, business_name, address, city, province,
                    postal_code, country, account_number, created_at, updated_at
                ) VALUES (
                    1, 1, 'Existing Vendor', 'vendor@example.test', 'Existing Vendor Ltd.',
                    '2 Main Street', 'Toronto', 'ON', 'M5H 2N2', 'Canada', 'vendor-account',
                    CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
                )
                """);
    }
}
