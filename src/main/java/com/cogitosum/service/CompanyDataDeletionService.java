package com.cogitosum.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CompanyDataDeletionService {

    private final JdbcTemplate jdbcTemplate;

    public CompanyDataDeletionService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public void deleteCompanyData(Long companyId) {
        Long fallbackCompanyId = jdbcTemplate.queryForObject(
                "SELECT MIN(id) FROM companies WHERE id <> ?", Long.class, companyId);
        if (fallbackCompanyId == null) {
            throw new IllegalStateException("company.delete.error.last");
        }

        deleteCompanyRows("user_company_memberships", companyId);
        jdbcTemplate.update("""
                UPDATE app_users
                SET company_id = COALESCE(
                    (SELECT MIN(m.company_id) FROM user_company_memberships m
                     WHERE m.user_id = app_users.id),
                    ?),
                    updated_at = CURRENT_TIMESTAMP
                WHERE company_id = ?
                """, fallbackCompanyId, companyId);

        deleteByCompanyParent("document_attachment_contents", "attachment_id",
                "document_attachments", companyId);
        deleteCompanyRows("document_attachments", companyId);
        deleteByCompanyParent("invoice_final_pdfs", "invoice_id", "invoices", companyId);
        deleteByCompanyParent("credit_note_line_items", "credit_note_id", "credit_notes", companyId);
        deleteByCompanyParent("sales_quote_lines", "quote_id", "sales_quotes", companyId);
        deleteByCompanyParent("sales_quote_tax_lines", "quote_id", "sales_quotes", companyId);
        deleteCompanyRows("sales_quotes", companyId);
        deleteCompanyRows("credit_note_refunds", companyId);
        deleteCompanyRows("credit_note_allocations", companyId);
        deleteByCompanyParent("line_items", "invoice_id", "invoices", companyId);
        deleteCompanyRows("payments", companyId);
        deleteByCompanyParent("bill_line_items", "bill_id", "bills", companyId);
        deleteCompanyRows("bill_payments", companyId);
        deleteByCompanyParent("bank_reconciliation_report_lines", "session_id",
                "bank_reconciliation_sessions", companyId);
        deleteCompanyRows("bank_transactions", companyId);
        deleteByCompanyParent("cheque_expenses", "cheque_id", "written_cheques", companyId);
        jdbcTemplate.update("UPDATE credit_card_charges SET reissue_of_id = NULL WHERE company_id = ?",
                companyId);
        deleteCompanyRows("credit_card_charges", companyId);
        deleteCompanyRows("transfers", companyId);
        jdbcTemplate.update("UPDATE written_cheques SET reissue_of_id = NULL WHERE company_id = ?", companyId);
        deleteCompanyRows("written_cheques", companyId);
        deleteByCompanyParent("investment_positions", "snapshot_id", "investment_snapshots", companyId);
        deleteCompanyRows("investment_transfers", companyId);
        deleteCompanyRows("investment_snapshots", companyId);
        deleteByCompanyParent("tax_return_row_snapshots", "period_id", "tax_filing_periods", companyId);
        deleteCompanyRows("tax_filing_settlements", companyId);
        deleteCompanyRows("tax_filing_periods", companyId);
        deleteCompanyRows("document_audit_events", companyId);
        deleteCompanyRows("fiscal_year_audit_events", companyId);
        deleteCompanyRows("fiscal_years", companyId);
        deleteCompanyRows("general_ledger", companyId);
        deleteByCompanyParent("journal_entries", "journal_id", "general_journals", companyId);
        jdbcTemplate.update("""
                DELETE FROM tax_group_items
                WHERE tax_group_id IN (SELECT id FROM tax_groups WHERE company_id = ?)
                   OR tax_item_id IN (SELECT id FROM tax_items WHERE company_id = ?)
                """, companyId, companyId);
        deleteCompanyRows("tax_codes", companyId);
        deleteCompanyRows("bank_categorization_rules", companyId);
        deleteCompanyRows("bank_reconciliation_sessions", companyId);
        deleteCompanyRows("bills", companyId);
        deleteCompanyRows("credit_notes", companyId);
        deleteCompanyRows("invoices", companyId);
        deleteCompanyRows("tax_groups", companyId);
        deleteCompanyRows("tax_items", companyId);
        deleteCompanyRows("customers", companyId);
        deleteCompanyRows("vendors", companyId);
        deleteCompanyRows("tax_agencies", companyId);
        deleteCompanyRows("general_journals", companyId);
        jdbcTemplate.update("UPDATE chart_of_accounts SET parent_account_id = NULL WHERE company_id = ?",
                companyId);
        deleteCompanyRows("chart_of_accounts", companyId);
        deleteCompanyRows("investment_institutions", companyId);
        deleteCompanyRows("invoice_templates", companyId);
    }

    private void deleteCompanyRows(String table, Long companyId) {
        jdbcTemplate.update("DELETE FROM " + table + " WHERE company_id = ?", companyId);
    }

    private void deleteByCompanyParent(String childTable, String childForeignKey,
                                       String parentTable, Long companyId) {
        jdbcTemplate.update("DELETE FROM " + childTable + " WHERE " + childForeignKey
                + " IN (SELECT id FROM " + parentTable + " WHERE company_id = ?)", companyId);
    }
}
