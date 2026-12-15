package com.cogitosum.service;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompanyDataDeletionServiceTest {

    @Test
    void deletesCompanyOwnedRecordsInForeignKeyOrderAndPreservesSharedUsers() throws Exception {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            SingleConnectionDataSource dataSource = new SingleConnectionDataSource(connection, true);
            try {
                new ResourceDatabasePopulator(new ClassPathResource("schema-sqlite.sql")).execute(dataSource);
                JdbcTemplate jdbc = new JdbcTemplate(dataSource);
                seedCompanyData(jdbc);

                new CompanyDataDeletionService(jdbc).deleteCompanyData(1L);
                jdbc.update("DELETE FROM companies WHERE id = ?", 1L);

                List<Map<String, Object>> foreignKeyViolations =
                        jdbc.queryForList("PRAGMA foreign_key_check");
                assertTrue(foreignKeyViolations.isEmpty(), foreignKeyViolations.toString());

                for (String table : List.of(
                        "bank_categorization_rules", "bank_reconciliation_sessions", "bank_transactions",
                        "bill_payments", "bills", "chart_of_accounts", "credit_card_charges",
                        "credit_note_allocations", "credit_note_refunds", "credit_notes", "customers",
                        "document_attachments", "fiscal_years", "general_journals", "general_ledger",
                        "investment_institutions", "investment_snapshots", "investment_transfers",
                        "invoice_templates", "invoices", "payments", "sales_quotes", "tax_agencies", "tax_codes",
                        "tax_filing_periods", "tax_filing_settlements", "tax_groups", "tax_items", "transfers", "vendors",
                        "written_cheques")) {
                    assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM " + table + " WHERE company_id = 1"),
                            table);
                }
                for (String table : List.of(
                        "bank_reconciliation_report_lines", "bill_line_items", "cheque_expenses",
                        "credit_note_line_items", "document_attachment_contents", "invoice_final_pdfs",
                        "investment_positions", "journal_entries", "line_items", "sales_quote_lines",
                        "sales_quote_tax_lines", "tax_group_items",
                        "tax_return_row_snapshots")) {
                    assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM " + table), table);
                }

                assertEquals(2, count(jdbc, "SELECT COUNT(*) FROM app_users"));
                assertEquals(2, count(jdbc, "SELECT COUNT(*) FROM app_users WHERE company_id = 2"));
                assertEquals(1, count(jdbc, "SELECT COUNT(*) FROM user_company_memberships WHERE company_id = 2"));
                assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM user_company_memberships WHERE company_id = 1"));
            } finally {
                dataSource.destroy();
            }
        }
    }

    private void seedCompanyData(JdbcTemplate jdbc) {
        jdbc.update("""
                INSERT INTO companies (
                    id, name, legal_name, email, phone, address, city, province, postal_code, country,
                    currency, default_tax_province, fiscal_year_start_month, created_at, updated_at
                ) VALUES
                    (1, 'Deleted', 'Deleted Ltd.', 'deleted@example.test', '555-0101', '1 Main St',
                     'Laval', 'QC', 'H0H 0H0', 'Canada', 'CAD', 'QC', 7, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
                    (2, 'Kept', 'Kept Ltd.', 'kept@example.test', '555-0102', '2 Main St',
                     'Laval', 'QC', 'H0H 0H1', 'Canada', 'CAD', 'QC', 7, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO app_users (
                    id, company_id, full_name, email, password_hash, role, created_at, updated_at
                ) VALUES
                    (1, 1, 'Shared User', 'shared@example.test', 'hash', 'ADMIN', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
                    (2, 1, 'Unassigned User', 'unassigned@example.test', 'hash', 'ADMIN', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO user_company_memberships (user_id, company_id, role)
                VALUES (1, 1, 'ADMIN'), (1, 2, 'ADMIN'), (2, 1, 'ADMIN')
                """);
        jdbc.update("""
                INSERT INTO chart_of_accounts (
                    id, company_id, account_number, account_name, account_type, description,
                    is_active, created_at, updated_at, parent_account_id
                ) VALUES
                    (10, 1, '1000', 'Cash', 'ASSET', 'Cash', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, NULL),
                    (11, 1, '1010', 'Petty cash', 'ASSET', 'Petty cash', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 10)
                """);
        jdbc.update("""
                INSERT INTO customers (
                    id, company_id, name, email, business_name, address, city, province, postal_code, country,
                    created_at, updated_at
                ) VALUES (10, 1, 'Customer', 'customer@example.test', 'Customer Ltd.', '1 Main St',
                    'Laval', 'QC', 'H0H 0H0', 'Canada', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO invoices (
                    id, company_id, invoice_number, customer_id, invoice_date, due_date, status,
                    subtotal, gst_amount, hst_amount, qst_amount, total_amount, created_at, updated_at
                ) VALUES (10, 1, 'INV-1', 10, '2026-01-01', '2026-01-31', 'DRAFT',
                    100, 0, 0, 0, 100, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO sales_quotes (
                    id, company_id, customer_id, quote_number, quote_date, valid_until,
                    payment_terms_days, status, subtotal, gst_amount, hst_amount, qst_amount,
                    other_tax_amount, total_amount, created_at, updated_at
                ) VALUES (1, 1, 10, 'QUO-1', '2026-01-01', '2026-01-31',
                    30, 'DRAFT', 100, 0, 0, 0, 0, 100, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO sales_quote_lines (id, quote_id, line_number, description, quantity, unit_price)
                VALUES (1, 1, 1, 'Service', 1, 100)
                """);
        jdbc.update("""
                INSERT INTO sales_quote_tax_lines (
                    id, quote_id, tax_item_code, tax_item_name, tax_rate, agency_code,
                    agency_name, taxable_base, tax_amount
                ) VALUES (1, 1, 'GST-5', 'GST', 0.05, 'CRA', 'CRA', 100, 5)
                """);
        jdbc.update("INSERT INTO invoice_final_pdfs (invoice_id, pdf_data, created_at) VALUES (10, X'01', CURRENT_TIMESTAMP)");
        jdbc.update("""
                INSERT INTO line_items (id, invoice_id, description, quantity, unit_price, total)
                VALUES (10, 10, 'Service', 1, 100, 100)
                """);
        jdbc.update("""
                INSERT INTO credit_notes (
                    id, company_id, invoice_id, credit_note_number, credit_note_date, status, reason,
                    subtotal, gst_amount, hst_amount, qst_amount, total_amount, created_at, updated_at
                ) VALUES (10, 1, 10, 'CN-1', '2026-01-02', 'DRAFT', 'Correction',
                    10, 0, 0, 0, 10, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO credit_note_line_items (
                    id, credit_note_id, description, line_number, quantity, unit_price, total
                ) VALUES (10, 10, 'Correction', 1, 1, 10, 10)
                """);
        jdbc.update("""
                INSERT INTO credit_note_refunds (
                    id, company_id, credit_note_id, bank_account_id, amount, refund_date,
                    payment_method, reason, created_at, updated_at
                ) VALUES (10, 1, 10, 10, 5, '2026-01-03', 'CASH', 'Refund', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO credit_note_allocations (
                    id, company_id, credit_note_id, target_invoice_id, amount, allocation_date,
                    created_at, updated_at
                ) VALUES (10, 1, 10, 10, 5, '2026-01-03', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO payments (
                    id, company_id, invoice_id, bank_account_id, amount, payment_date,
                    payment_method, status, transaction_id, created_at, updated_at
                ) VALUES (10, 1, 10, 10, 10, '2026-01-03', 'CASH', 'POSTED', 'PAY-1',
                    CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO general_journals (
                    id, company_id, journal_number, journal_date, narrative, status, created_at, updated_at
                ) VALUES (10, 1, 'J-1', '2026-01-03', 'Test', 'POSTED', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO journal_entries (
                    id, journal_id, account_id, customer_id, debit, credit, line_number
                ) VALUES (10, 10, 10, 10, 10, 0, 1)
                """);
        jdbc.update("""
                INSERT INTO general_ledger (
                    id, company_id, account_id, debit_balance, credit_balance, balance, last_updated
                ) VALUES (10, 1, 10, 10, 0, 10, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO tax_agencies (id, company_id, code, name, created_at, updated_at)
                VALUES (10, 1, 'GST', 'GST', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO tax_items (
                    id, company_id, code, name, rate, agency_id, for_sales, for_purchases, created_at, updated_at
                ) VALUES (10, 1, 'GST5', 'GST 5%', 0.05, 10, 1, 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO tax_groups (id, company_id, code, name, created_at, updated_at)
                VALUES (10, 1, 'GST_GROUP', 'GST group', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("INSERT INTO tax_group_items (tax_group_id, tax_item_id) VALUES (10, 10)");
        jdbc.update("""
                INSERT INTO tax_codes (
                    id, company_id, code, name, sales_tax_group_id, purchase_tax_group_id, created_at, updated_at
                ) VALUES (10, 1, 'GST', 'GST', 10, 10, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO tax_filing_periods (
                    id, company_id, agency_id, period_start, period_end, status, tax_collected,
                    tax_itc, net_owing, created_at, updated_at
                ) VALUES (10, 1, 10, '2026-01-01', '2026-03-31', 'DRAFT', 10, 0, 10,
                    CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO tax_return_row_snapshots (
                    id, period_id, display_order, description_key, total, unmapped
                ) VALUES (10, 10, 1, 'tax.total', 1, 0)
                """);
        jdbc.update("""
                INSERT INTO vendors (
                    id, company_id, name, email, business_name, address, city, province, postal_code,
                    country, created_at, updated_at
                ) VALUES (10, 1, 'Vendor', 'vendor@example.test', 'Vendor Ltd.', '1 Main St',
                    'Laval', 'QC', 'H0H 0H0', 'Canada', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO bills (
                    id, company_id, bill_number, vendor_id, bill_date, due_date, status,
                    subtotal, gst_amount, hst_amount, qst_amount, total_amount, created_at, updated_at
                ) VALUES (10, 1, 'BILL-1', 10, '2026-01-01', '2026-01-31', 'DRAFT',
                    100, 0, 0, 0, 100, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO bill_line_items (id, bill_id, expense_account_id, description, quantity, unit_price, total)
                VALUES (10, 10, 10, 'Expense', 1, 100, 100)
                """);
        jdbc.update("""
                INSERT INTO bill_payments (
                    id, company_id, bill_id, bank_account_id, amount, payment_date, payment_method,
                    status, transaction_id, created_at, updated_at
                ) VALUES (10, 1, 10, 10, 10, '2026-01-03', 'CASH', 'POSTED', 'BILL-PAY-1',
                    CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO fiscal_years (
                    id, company_id, label, start_date, end_date, status, closing_journal_id, created_at, updated_at
                ) VALUES (10, 1, '2026', '2026-01-01', '2026-12-31', 'OPEN', 10,
                    CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO bank_reconciliation_sessions (
                    id, company_id, bank_account_id, statement_date, opening_balance,
                    transaction_total, ending_balance, completed_at
                ) VALUES (10, 1, 10, '2026-01-31', 0, 10, 10, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO bank_reconciliation_report_lines (
                    id, session_id, journal_entry_id, transaction_type, transaction_date, amount
                ) VALUES (10, 10, 10, 'PAYMENT', '2026-01-03', 10)
                """);
        jdbc.update("""
                INSERT INTO bank_categorization_rules (
                    id, company_id, name, match_text, priority, target_account_id, created_at
                ) VALUES (10, 1, 'Rule', 'test', 1, 10, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO bank_transactions (
                    id, company_id, bank_account_id, transaction_date, description, amount,
                    source_hash, source_row_hash, categorization_rule_id, reconciliation_session_id, created_at
                ) VALUES (10, 1, 10, '2026-01-03', 'Test', 10, 'source', 'row', 10, 10, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO written_cheques (
                    id, company_id, cheque_number, cheque_date, vendor_id, bank_account_id, amount, reissue_of_id
                ) VALUES (10, 1, 'C-1', '2026-01-03', 10, 10, 10, NULL),
                         (11, 1, 'C-2', '2026-01-04', 10, 10, 10, 10)
                """);
        jdbc.update("""
                INSERT INTO cheque_expenses (id, cheque_id, account_id, amount)
                VALUES (10, 10, 10, 10)
                """);
        jdbc.update("""
                INSERT INTO credit_card_charges (
                    id, company_id, vendor_id, charge_date, expense_account_id, card_account_id,
                    total_amount, net_amount, tax_amount, tax_regime, journal_id, reissue_of_id
                ) VALUES (10, 1, 10, '2026-01-03', 10, 10, 10, 10, 0, 'GST', 10, NULL),
                         (11, 1, 10, '2026-01-04', 10, 10, 10, 10, 0, 'GST', 10, 10)
                """);
        jdbc.update("""
                INSERT INTO transfers (
                    id, company_id, from_account_id, to_account_id, amount, journal_id, created_at
                ) VALUES (10, 1, 10, 11, 10, 10, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO investment_institutions (
                    id, company_id, name, account_number, currency, institution_type, created_at
                ) VALUES (10, 1, 'Institution', 'A-1', 'CAD', 'BANK', CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO investment_snapshots (
                    id, company_id, institution_id, snapshot_date, snapshot_source, created_at
                ) VALUES (10, 1, 10, '2026-01-31', 'MANUAL', CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO investment_positions (
                    id, snapshot_id, symbol, description, quantity, average_unit_cost,
                    acquisition_value, market_price, market_value
                ) VALUES (10, 10, 'ABC', 'Security', 1, 10, 10, 10, 10)
                """);
        jdbc.update("""
                INSERT INTO investment_transfers (
                    id, company_id, from_institution_id, to_institution_id, amount, transfer_date, created_at
                ) VALUES (10, 1, 10, 10, 10, '2026-01-31', CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO document_attachments (
                    id, company_id, invoice_id, filename, content_type, content_length, created_at
                ) VALUES (10, 1, 10, 'invoice.pdf', 'application/pdf', 1, CURRENT_TIMESTAMP)
                """);
        jdbc.update("INSERT INTO document_attachment_contents (attachment_id, content) VALUES (10, X'01')");
        jdbc.update("""
                INSERT INTO invoice_templates (
                    id, company_id, name, language_tag, original_filename, template_data, created_at
                ) VALUES ('template-1', 1, 'Template', 'en', 'template.docx', X'01', CURRENT_TIMESTAMP)
                """);
    }

    private int count(JdbcTemplate jdbc, String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }
}
