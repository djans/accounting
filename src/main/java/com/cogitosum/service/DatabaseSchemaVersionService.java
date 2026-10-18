package com.cogitosum.service;

import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Service
public class DatabaseSchemaVersionService {

    public static final SchemaVersion BASELINE_VERSION = new SchemaVersion(1, 0, 0);
    public static final String VERSION_TABLE = "schema_version_history";
    private static final List<SqliteDateColumn> SQLITE_DATE_COLUMNS = List.of(
            new SqliteDateColumn("bank_reconciliation_report_lines", "transaction_date"),
            new SqliteDateColumn("bank_reconciliation_sessions", "statement_date"),
            new SqliteDateColumn("bank_transactions", "transaction_date"),
            new SqliteDateColumn("bills", "bill_date"),
            new SqliteDateColumn("bills", "due_date"),
            new SqliteDateColumn("bill_payments", "payment_date"),
            new SqliteDateColumn("chart_of_accounts", "opening_balance_date"),
            new SqliteDateColumn("credit_card_charges", "charge_date"),
            new SqliteDateColumn("credit_notes", "credit_note_date"),
            new SqliteDateColumn("credit_note_allocations", "allocation_date"),
            new SqliteDateColumn("credit_note_allocations", "reversal_date"),
            new SqliteDateColumn("credit_note_refunds", "refund_date"),
            new SqliteDateColumn("fiscal_years", "start_date"),
            new SqliteDateColumn("fiscal_years", "end_date"),
            new SqliteDateColumn("fiscal_years", "closed_date"),
            new SqliteDateColumn("general_journals", "journal_date"),
            new SqliteDateColumn("invoices", "invoice_date"),
            new SqliteDateColumn("invoices", "due_date"),
            new SqliteDateColumn("investment_snapshots", "snapshot_date"),
            new SqliteDateColumn("investment_transfers", "transfer_date"),
            new SqliteDateColumn("payments", "payment_date"),
            new SqliteDateColumn("tax_filing_periods", "period_start"),
            new SqliteDateColumn("tax_filing_periods", "period_end"),
            new SqliteDateColumn("tax_filing_periods", "filed_date"),
            new SqliteDateColumn("tax_filing_periods", "paid_date"),
            new SqliteDateColumn("transfers", "transfer_date"),
            new SqliteDateColumn("written_cheques", "cheque_date"));

    private static final List<SchemaMigration> MIGRATIONS = List.of(
            new SchemaMigration(
                    new SchemaVersion(1, 1, 0),
                    "database.schema.version.1.1.0.title",
                    "database.schema.version.1.1.0.description",
                    "db/migration/V1_1_0__schema_version_ledger.sql",
                    false),
            new SchemaMigration(
                    new SchemaVersion(1, 2, 0),
                    "database.schema.version.1.2.0.title",
                    "database.schema.version.1.2.0.description",
                    "db/migration/V1_2_0__invoice_tax_regime.sql",
                    false,
                    "invoices",
                    "tax_regime"),
            new SchemaMigration(
                    new SchemaVersion(1, 3, 0),
                    "database.schema.version.1.3.0.title",
                    "database.schema.version.1.3.0.description",
                    "db/migration/V1_3_0__company_scoped_roles_and_short_ids.sql",
                    false,
                    "user_company_memberships",
                    "role"),
            new SchemaMigration(
                    new SchemaVersion(1, 4, 0),
                    "database.schema.version.1.4.0.title",
                    "database.schema.version.1.4.0.description",
                    "db/migration/V1_4_0__bank_import_categorization.sql",
                    false),
            new SchemaMigration(
                    new SchemaVersion(1, 5, 0),
                    "database.schema.version.1.5.0.title",
                    "database.schema.version.1.5.0.description",
                    "db/migration/V1_5_0__company_logos_and_document_corrections.sql",
                    false),
            new SchemaMigration(
                    new SchemaVersion(1, 6, 0),
                    "database.schema.version.1.6.0.title",
                    "database.schema.version.1.6.0.description",
                    "db/migration/V1_6_0__company_invoice_templates.sql",
                    false),
            new SchemaMigration(
                    new SchemaVersion(1, 7, 0),
                    "database.schema.version.1.7.0.title",
                    "database.schema.version.1.7.0.description",
                    "db/migration/V1_7_0__invoice_final_pdfs.sql",
                    false),
            new SchemaMigration(
                    new SchemaVersion(1, 8, 0),
                    "database.schema.version.1.8.0.title",
                    "database.schema.version.1.8.0.description",
                    "db/migration/V1_8_0__credit_notes.sql",
                    false),
            new SchemaMigration(
                    new SchemaVersion(1, 9, 0),
                    "database.schema.version.1.9.0.title",
                    "database.schema.version.1.9.0.description",
                    "db/migration/V1_9_0__credit_note_refunds.sql",
                    false),
            new SchemaMigration(
                    new SchemaVersion(1, 10, 0),
                    "database.schema.version.1.10.0.title",
                    "database.schema.version.1.10.0.description",
                    "db/migration/V1_10_0__credit_note_allocations.sql",
                    false),
            new SchemaMigration(
                    new SchemaVersion(1, 11, 0),
                    "database.schema.version.1.11.0.title",
                    "database.schema.version.1.11.0.description",
                    "db/migration/V1_11_0__customer_profile_fields.sql",
                    false),
            new SchemaMigration(
                    new SchemaVersion(1, 12, 0),
                    "database.schema.version.1.12.0.title",
                    "database.schema.version.1.12.0.description",
                    "db/migration/V1_12_0__payment_vendor_and_date_fixes.sql",
                    false),
            new SchemaMigration(
                    new SchemaVersion(1, 13, 0),
                    "database.schema.version.1.13.0.title",
                    "database.schema.version.1.13.0.description",
                    "db/migration/V1_13_0__sqlite_date_compatibility.sql",
                    false),
            new SchemaMigration(
                    new SchemaVersion(1, 14, 0),
                    "database.schema.version.1.14.0.title",
                    "database.schema.version.1.14.0.description",
                    "db/migration/V1_14_0__sqlite_jdbc_date_storage.sql",
                    true),
            new SchemaMigration(
                    new SchemaVersion(1, 15, 0),
                    "database.schema.version.1.15.0.title",
                    "database.schema.version.1.15.0.description",
                    "db/migration/V1_15_0__investment_module.sql",
                    false));

    private final DataSource dataSource;

    public DatabaseSchemaVersionService(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public Status getStatus() {
        try (Connection connection = dataSource.getConnection()) {
            return getStatus(connection);
        } catch (SQLException exception) {
            throw new DataAccessResourceFailureException(
                    "Could not determine the database schema version.", exception);
        }
    }

    public synchronized Status applyPendingMigrations() {
        try (Connection connection = dataSource.getConnection()) {
            return applyPendingMigrations(connection);
        } catch (SQLException exception) {
            throw new DataAccessResourceFailureException(
                    "Could not apply the database schema migrations.", exception);
        }
    }

    public synchronized Status applyPendingMigrations(Connection connection) {
        try {
            boolean originalAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(true);
            try {
                Status before = getStatus(connection);
                if (!before.migrationPossible()) {
                    throw new IllegalStateException(before.issue());
                }

                for (SchemaMigration migration : before.pendingMigrations()) {
                    if (migration.version().equals(new SchemaVersion(1, 3, 0))) {
                        applyCompanyRolesAndShortIds(connection);
                    } else if (migration.version().equals(new SchemaVersion(1, 4, 0))) {
                        applyBankImportCategorization(connection);
                    } else if (migration.version().equals(new SchemaVersion(1, 5, 0))) {
                        applyCompanyLogosAndDocumentCorrections(connection);
                    } else if (migration.version().equals(new SchemaVersion(1, 6, 0))) {
                        applyCompanyInvoiceTemplates(connection);
                    } else if (migration.version().equals(new SchemaVersion(1, 7, 0))) {
                        applyInvoiceFinalPdfs(connection);
                    } else if (migration.version().equals(new SchemaVersion(1, 8, 0))) {
                        applyCreditNotes(connection);
                    } else if (migration.version().equals(new SchemaVersion(1, 9, 0))) {
                        applyCreditNoteRefunds(connection);
                    } else if (migration.version().equals(new SchemaVersion(1, 10, 0))) {
                        applyCreditNoteAllocations(connection);
                    } else if (migration.version().equals(new SchemaVersion(1, 11, 0))) {
                        applyCustomerProfileFields(connection);
                    } else if (migration.version().equals(new SchemaVersion(1, 12, 0))) {
                        applyPaymentVendorAndDateFixes(connection);
                    } else if (migration.version().equals(new SchemaVersion(1, 13, 0))) {
                        normalizeLegacySqliteDates(connection);
                    } else if (migration.version().equals(new SchemaVersion(1, 14, 0))) {
                        convertLegacySqliteDateStorage(connection);
                    } else if (migration.version().equals(new SchemaVersion(1, 15, 0))) {
                        applyInvestmentSchema(connection);
                    } else if (!migration.columnAlreadyExists() || !columnExists(
                            connection, migration.idempotencyTable(), migration.idempotencyColumn())) {
                        ClassPathResource script = new ClassPathResource(migration.resource());
                        new ResourceDatabasePopulator(script).populate(connection);
                    }
                    updateVersion(connection, migration.version());
                }
                return getStatus(connection);
            } finally {
                connection.setAutoCommit(originalAutoCommit);
            }
        } catch (SQLException exception) {
            throw new DataAccessResourceFailureException(
                    "Could not apply the database schema migrations.", exception);
        }
    }

    public void ensureCompanyProfileColumnsBeforeAuthentication() {
        try (Connection connection = dataSource.getConnection()) {
            applyCompanyLogosAndDocumentCorrections(connection);
        } catch (SQLException exception) {
            throw new DataAccessResourceFailureException(
                    "Could not ensure company profile columns are available for authentication.", exception);
        }
    }

    private Status getStatus(Connection connection) throws SQLException {
        String currentVersion = readCurrentVersion(connection);
        SchemaVersion parsedCurrent;
        try {
            parsedCurrent = SchemaVersion.parse(currentVersion);
        } catch (IllegalArgumentException exception) {
            return status(currentVersion, null, exception.getMessage());
        }

        boolean knownVersion = parsedCurrent.equals(BASELINE_VERSION)
                || MIGRATIONS.stream().anyMatch(migration -> migration.version().equals(parsedCurrent));
        if (!knownVersion) {
            return status(currentVersion, parsedCurrent,
                    "The database version is not in this application's migration history.");
        }

        SchemaVersion latest = latestVersion();
        if (parsedCurrent.compareTo(latest) > 0) {
            return status(currentVersion, parsedCurrent,
                    "The database schema is newer than this application supports.");
        }

        List<SchemaMigration> pending = MIGRATIONS.stream()
                .filter(migration -> migration.version().compareTo(parsedCurrent) > 0)
                .sorted(Comparator.comparing(SchemaMigration::version))
                .toList();
        for (SchemaMigration migration : pending) {
            if (!new ClassPathResource(migration.resource()).exists()) {
                return new Status(currentVersion, latest.toString(), versionHistory(currentVersion, parsedCurrent),
                        pending, false, false,
                        "A required migration script is missing: " + migration.resource());
            }
        }

        return new Status(currentVersion, latest.toString(), versionHistory(currentVersion, parsedCurrent),
                pending, true, pending.isEmpty(), null);
    }

    private Status status(String currentVersion, SchemaVersion parsedCurrent, String issue) {
        SchemaVersion latest = latestVersion();
        return new Status(currentVersion, latest.toString(), versionHistory(currentVersion, parsedCurrent),
                List.of(), false, false, issue);
    }

    private String readCurrentVersion(Connection connection) throws SQLException {
        if (!versionTableExists(connection)) {
            return BASELINE_VERSION.toString();
        }
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT version FROM " + VERSION_TABLE + " WHERE singleton_id = 1")) {
            return result.next() ? result.getString(1) : BASELINE_VERSION.toString();
        }
    }

    private boolean versionTableExists(Connection connection) throws SQLException {
        boolean sqlite = isSqlite(connection);
        if (sqlite) {
            return findTableName(connection, VERSION_TABLE) != null;
        }
        try (ResultSet tables = connection.getMetaData().getTables(connection.getCatalog(), null, "%",
                new String[]{"TABLE"})) {
            while (tables.next()) {
                if (VERSION_TABLE.equalsIgnoreCase(tables.getString("TABLE_NAME"))) {
                    return true;
                }
            }
        }
        return false;
    }

    private void updateVersion(Connection connection, SchemaVersion version) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "UPDATE " + VERSION_TABLE + " SET version = ?, applied_at = CURRENT_TIMESTAMP "
                        + "WHERE singleton_id = 1")) {
            statement.setString(1, version.toString());
            if (statement.executeUpdate() != 1) {
                throw new IllegalStateException(
                        "Migration " + version + " completed without a version ledger row.");
            }
        }
    }

    private boolean columnExists(Connection connection, String table, String column) throws SQLException {
        boolean sqlite = isSqlite(connection);
        String catalog = sqlite ? null : connection.getCatalog();
        String actualTable = findTableName(connection, table);
        if (actualTable == null) {
            return false;
        }
        if (sqlite) {
            String escapedTable = actualTable.replace("\"", "\"\"");
            try (Statement statement = connection.createStatement();
                 ResultSet columns = statement.executeQuery("PRAGMA table_info(\"" + escapedTable + "\")")) {
                while (columns.next()) {
                    if (column.equalsIgnoreCase(columns.getString("name"))) {
                        return true;
                    }
                }
            }
            return false;
        }
        try (ResultSet columns = connection.getMetaData().getColumns(
                catalog, null, actualTable, "%")) {
            while (columns.next()) {
                if (table.equalsIgnoreCase(columns.getString("TABLE_NAME"))
                        && column.equalsIgnoreCase(columns.getString("COLUMN_NAME"))) {
                    return true;
                }
            }
        }
        return false;
    }

    private void applyCompanyRolesAndShortIds(Connection connection) throws SQLException {
        boolean hasMembershipRole = columnExists(connection, "user_company_memberships", "role");
        boolean hasShortId = columnExists(connection, "app_users", "short_id");
        boolean hasShortIdIndex = hasShortIdIndex(connection);
        if (!hasMembershipRole) {
            execute(connection, "ALTER TABLE user_company_memberships "
                    + "ADD COLUMN role VARCHAR(32) NOT NULL DEFAULT 'AUDITOR'");
        }
        if (!hasMembershipRole || !hasShortId || !hasShortIdIndex) {
            execute(connection, "UPDATE user_company_memberships SET role = COALESCE(("
                    + "SELECT CASE WHEN app_users.role = 'VIEWER' THEN 'AUDITOR' ELSE app_users.role END "
                    + "FROM app_users WHERE app_users.id = user_company_memberships.user_id), 'AUDITOR')");
        }
        if (!hasShortId) {
            execute(connection, "ALTER TABLE app_users ADD COLUMN short_id VARCHAR(7)");
        }
        if (!hasShortIdIndex) {
            execute(connection, "CREATE UNIQUE INDEX uk_app_users_short_id ON app_users (short_id)");
        }
    }

    private void applyBankImportCategorization(Connection connection) throws SQLException {
        if (tableExists(connection, "bank_transactions")) {
            addColumnIfMissing(connection, "bank_transactions", "fit_id", "VARCHAR(255) NULL");
            addColumnIfMissing(connection, "bank_transactions", "suggested_category_id", "BIGINT NULL");
            addColumnIfMissing(connection, "bank_transactions", "categorization_rule_id", "BIGINT NULL");
            addColumnIfMissing(connection, "bank_transactions", "category_reviewed", "BOOLEAN NOT NULL DEFAULT FALSE");
        }
        boolean sqlite = connection.getMetaData().getDatabaseProductName()
                .toLowerCase(Locale.ROOT).contains("sqlite");
        if (!tableExists(connection, "bank_categorization_rules")) {
            String id = sqlite ? "id INTEGER PRIMARY KEY AUTOINCREMENT"
                    : "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY";
            execute(connection, "CREATE TABLE bank_categorization_rules ("
                    + id + ", company_id BIGINT NOT NULL, name VARCHAR(120) NOT NULL, "
                    + "match_text VARCHAR(255) NOT NULL, priority INTEGER NOT NULL, "
                    + "target_account_id BIGINT NOT NULL, active BOOLEAN NOT NULL DEFAULT TRUE, "
                    + "created_at " + (sqlite ? "DATETIME" : "DATETIME(6)") + " NOT NULL, "
                    + "CONSTRAINT fk_bank_categorization_rules_company FOREIGN KEY (company_id) REFERENCES companies (id), "
                    + "CONSTRAINT fk_bank_categorization_rules_account FOREIGN KEY (target_account_id) "
                    + "REFERENCES chart_of_accounts (id))");
        }
        createIndexIfMissing(connection, "idx_bank_categorization_rules_company_priority",
                "bank_categorization_rules", "company_id, priority, id");
        if (tableExists(connection, "bank_transactions")) {
            createIndexIfMissing(connection, "idx_bank_transactions_suggested_category",
                    "bank_transactions", "company_id, suggested_category_id");
            if (!sqlite) {
                ensureForeignKey(connection, "bank_transactions", "suggested_category_id",
                        "chart_of_accounts", "fk_bank_transactions_suggested_category");
                ensureForeignKey(connection, "bank_transactions", "categorization_rule_id",
                        "bank_categorization_rules", "fk_bank_transactions_categorization_rule");
            }
        }
    }

    private void applyInvestmentSchema(Connection connection) throws SQLException {
        boolean sqlite = connection.getMetaData().getDatabaseProductName()
                .toLowerCase(Locale.ROOT).contains("sqlite");
        String identity = sqlite ? "id INTEGER PRIMARY KEY AUTOINCREMENT"
                : "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY";
        String dateTime = sqlite ? "DATETIME" : "DATETIME(6)";
        execute(connection, "CREATE TABLE IF NOT EXISTS investment_institutions ("
                + identity + ", company_id BIGINT NOT NULL, name VARCHAR(160) NOT NULL, "
                + "account_number VARCHAR(80) NOT NULL, currency VARCHAR(3) NOT NULL, "
                + "address VARCHAR(1000) NULL, institution_type VARCHAR(24) NOT NULL, "
                + "created_at " + dateTime + " NOT NULL, "
                + "CONSTRAINT uk_investment_institutions_company_account UNIQUE (company_id, account_number), "
                + "CONSTRAINT fk_investment_institutions_company FOREIGN KEY (company_id) "
                + "REFERENCES companies (id))");
        execute(connection, "CREATE TABLE IF NOT EXISTS investment_snapshots ("
                + identity + ", company_id BIGINT NOT NULL, institution_id BIGINT NOT NULL, "
                + "snapshot_date DATE NOT NULL, snapshot_source VARCHAR(12) NOT NULL, "
                + "source_filename VARCHAR(255) NULL, "
                + "created_at " + dateTime + " NOT NULL, "
                + "CONSTRAINT uk_investment_snapshots_institution_date "
                + "UNIQUE (company_id, institution_id, snapshot_date), "
                + "CONSTRAINT fk_investment_snapshots_company FOREIGN KEY (company_id) REFERENCES companies (id), "
                + "CONSTRAINT fk_investment_snapshots_institution FOREIGN KEY (institution_id) "
                + "REFERENCES investment_institutions (id))");
        execute(connection, "CREATE TABLE IF NOT EXISTS investment_positions ("
                + identity + ", snapshot_id BIGINT NOT NULL, symbol VARCHAR(64) NOT NULL, "
                + "description VARCHAR(255) NOT NULL, quantity DECIMAL(24,8) NOT NULL, "
                + "average_unit_cost DECIMAL(24,8) NOT NULL, acquisition_value DECIMAL(19,2) NOT NULL, "
                + "market_price DECIMAL(24,8) NOT NULL, day_change_amount DECIMAL(19,2) NULL, "
                + "day_change_percent DECIMAL(10,5) NULL, market_value DECIMAL(19,2) NOT NULL, "
                + "accrued_interest DECIMAL(19,2) NULL, unrealized_gain DECIMAL(19,2) NULL, "
                + "unrealized_gain_percent DECIMAL(10,5) NULL, borrowing_value DECIMAL(19,2) NULL, "
                + "CONSTRAINT uk_investment_positions_snapshot_symbol UNIQUE (snapshot_id, symbol), "
                + "CONSTRAINT fk_investment_positions_snapshot FOREIGN KEY (snapshot_id) "
                + "REFERENCES investment_snapshots (id) ON DELETE CASCADE)");
        execute(connection, "CREATE TABLE IF NOT EXISTS investment_transfers ("
                + identity + ", company_id BIGINT NOT NULL, from_institution_id BIGINT NOT NULL, "
                + "to_institution_id BIGINT NOT NULL, amount DECIMAL(19,2) NOT NULL, transfer_date DATE NOT NULL, "
                + "symbol VARCHAR(64) NULL, quantity DECIMAL(24,8) NULL, notes VARCHAR(1000) NULL, "
                + "created_at " + dateTime + " NOT NULL, "
                + "CONSTRAINT fk_investment_transfers_company FOREIGN KEY (company_id) REFERENCES companies (id), "
                + "CONSTRAINT fk_investment_transfers_from FOREIGN KEY (from_institution_id) "
                + "REFERENCES investment_institutions (id), "
                + "CONSTRAINT fk_investment_transfers_to FOREIGN KEY (to_institution_id) "
                + "REFERENCES investment_institutions (id))");
        createIndexIfMissing(connection, "idx_investment_institutions_company",
                "investment_institutions", "company_id");
        createIndexIfMissing(connection, "idx_investment_snapshots_company_date",
                "investment_snapshots", "company_id, snapshot_date");
        createIndexIfMissing(connection, "idx_investment_positions_snapshot",
                "investment_positions", "snapshot_id");
        createIndexIfMissing(connection, "idx_investment_transfers_company_date",
                "investment_transfers", "company_id, transfer_date");
    }

    private void applyCompanyLogosAndDocumentCorrections(Connection connection) throws SQLException {
        boolean sqlite = connection.getMetaData().getDatabaseProductName()
                .toLowerCase(Locale.ROOT).contains("sqlite");
        String binaryType = sqlite ? "BLOB" : "MEDIUMBLOB";
        String dateTimeType = sqlite ? "DATETIME" : "DATETIME(6)";
        addColumnIfMissing(connection, "companies", "logo_data", binaryType + " NULL");
        addColumnIfMissing(connection, "companies", "logo_content_type", "VARCHAR(100) NULL");
        addColumnIfMissing(connection, "invoices", "cancellation_reason", "VARCHAR(1000) NULL");
        addColumnIfMissing(connection, "invoices", "cancelled_at", dateTimeType + " NULL");
        addColumnIfMissing(connection, "bills", "cancellation_reason", "VARCHAR(1000) NULL");
        addColumnIfMissing(connection, "bills", "cancelled_at", dateTimeType + " NULL");
    }

    private void applyCompanyInvoiceTemplates(Connection connection) throws SQLException {
        String databaseProduct = connection.getMetaData().getDatabaseProductName()
                .toLowerCase(Locale.ROOT);
        boolean sqlite = databaseProduct.contains("sqlite");
        String binaryType = databaseProduct.contains("mysql") ? "MEDIUMBLOB" : "BLOB";
        String createTable = "CREATE TABLE IF NOT EXISTS invoice_templates ("
                + "id VARCHAR(36) NOT NULL PRIMARY KEY, "
                + "company_id BIGINT NOT NULL, "
                + "name VARCHAR(120) NOT NULL, "
                + "language_tag VARCHAR(35) NOT NULL, "
                + "original_filename VARCHAR(255) NOT NULL, "
                + "template_data " + binaryType + " NOT NULL, "
                + "created_at " + (sqlite ? "DATETIME" : "DATETIME(6)") + " NOT NULL, "
                + "CONSTRAINT uk_invoice_templates_company_language_name "
                + "UNIQUE (company_id, language_tag, name), "
                + "CONSTRAINT fk_invoice_templates_company FOREIGN KEY (company_id) "
                + "REFERENCES companies (id) ON DELETE CASCADE)";
        execute(connection, createTable);
        createIndexIfMissing(connection, "idx_invoice_templates_company", "invoice_templates", "company_id");
    }

    private void applyInvoiceFinalPdfs(Connection connection) throws SQLException {
        String databaseProduct = connection.getMetaData().getDatabaseProductName()
                .toLowerCase(Locale.ROOT);
        boolean sqlite = databaseProduct.contains("sqlite");
        String invoiceIdType = sqlite ? "INTEGER" : "BIGINT";
        String binaryType = databaseProduct.contains("mysql") ? "LONGBLOB" : "BLOB";
        String dateTimeType = sqlite ? "DATETIME" : "DATETIME(6)";
        execute(connection, "CREATE TABLE IF NOT EXISTS invoice_final_pdfs ("
                + "invoice_id " + invoiceIdType + " NOT NULL PRIMARY KEY, "
                + "pdf_data " + binaryType + " NOT NULL, "
                + "created_at " + dateTimeType + " NOT NULL, "
                + "CONSTRAINT fk_invoice_final_pdfs_invoice FOREIGN KEY (invoice_id) "
                + "REFERENCES invoices (id) ON DELETE CASCADE)");
    }

    private void applyCreditNotes(Connection connection) throws SQLException {
        String databaseProduct = connection.getMetaData().getDatabaseProductName()
                .toLowerCase(Locale.ROOT);
        boolean sqlite = databaseProduct.contains("sqlite");
        String idDefinition = sqlite ? "INTEGER NOT NULL PRIMARY KEY"
                : "BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY";
        String dateTimeType = sqlite ? "DATETIME" : "DATETIME(6)";
        String companyIdType = sqlite ? "INTEGER" : "BIGINT";
        execute(connection, "CREATE TABLE IF NOT EXISTS credit_notes ("
                + "id " + idDefinition + ", "
                + "company_id " + companyIdType + " NOT NULL, "
                + "invoice_id " + (sqlite ? "INTEGER" : "BIGINT") + " NOT NULL, "
                + "credit_note_number VARCHAR(255) NOT NULL, "
                + "credit_note_date DATE NOT NULL, "
                + "status VARCHAR(32) NOT NULL, "
                + "reason VARCHAR(1000) NOT NULL, "
                + "subtotal DECIMAL(19, 2) NOT NULL, "
                + "gst_amount DECIMAL(19, 2) NOT NULL, "
                + "hst_amount DECIMAL(19, 2) NOT NULL, "
                + "qst_amount DECIMAL(19, 2) NOT NULL, "
                + "total_amount DECIMAL(19, 2) NOT NULL, "
                + "issued_at " + dateTimeType + " NULL, "
                + "created_at " + dateTimeType + " NOT NULL, "
                + "updated_at " + dateTimeType + " NOT NULL, "
                + "CONSTRAINT uk_credit_notes_company_number UNIQUE (company_id, credit_note_number), "
                + "CONSTRAINT fk_credit_notes_company FOREIGN KEY (company_id) REFERENCES companies (id), "
                + "CONSTRAINT fk_credit_notes_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id))");
        execute(connection, "CREATE TABLE IF NOT EXISTS credit_note_line_items ("
                + "id " + idDefinition + ", "
                + "credit_note_id " + (sqlite ? "INTEGER" : "BIGINT") + " NOT NULL, "
                + "description VARCHAR(500) NOT NULL, "
                + "line_number INTEGER NOT NULL, "
                + "quantity DECIMAL(19, 2) NOT NULL, "
                + "unit_price DECIMAL(19, 2) NOT NULL, "
                + "total DECIMAL(19, 2) NOT NULL, "
                + "CONSTRAINT fk_credit_note_lines_note FOREIGN KEY (credit_note_id) "
                + "REFERENCES credit_notes (id) ON DELETE CASCADE)");
        createIndexIfMissing(connection, "idx_credit_notes_company", "credit_notes", "company_id");
        createIndexIfMissing(connection, "idx_credit_notes_invoice", "credit_notes", "invoice_id");
        createIndexIfMissing(connection, "idx_credit_note_lines_note", "credit_note_line_items", "credit_note_id");
    }

    private void applyCreditNoteRefunds(Connection connection) throws SQLException {
        String databaseProduct = connection.getMetaData().getDatabaseProductName()
                .toLowerCase(Locale.ROOT);
        boolean sqlite = databaseProduct.contains("sqlite");
        String idDefinition = sqlite ? "INTEGER NOT NULL PRIMARY KEY"
                : "BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY";
        String idType = sqlite ? "INTEGER" : "BIGINT";
        String dateTimeType = sqlite ? "DATETIME" : "DATETIME(6)";
        execute(connection, "CREATE TABLE IF NOT EXISTS credit_note_refunds ("
                + "id " + idDefinition + ", "
                + "company_id " + idType + " NOT NULL, "
                + "credit_note_id " + idType + " NOT NULL, "
                + "bank_account_id " + idType + " NOT NULL, "
                + "amount DECIMAL(19, 2) NOT NULL, "
                + "refund_date DATE NOT NULL, "
                + "payment_method VARCHAR(32) NOT NULL, "
                + "transaction_id VARCHAR(255) NULL, "
                + "reason VARCHAR(1000) NOT NULL, "
                + "created_at " + dateTimeType + " NOT NULL, "
                + "updated_at " + dateTimeType + " NOT NULL, "
                + "CONSTRAINT uk_credit_note_refunds_company_reference "
                + "UNIQUE (company_id, transaction_id), "
                + "CONSTRAINT fk_credit_note_refunds_company FOREIGN KEY (company_id) "
                + "REFERENCES companies (id), "
                + "CONSTRAINT fk_credit_note_refunds_note FOREIGN KEY (credit_note_id) "
                + "REFERENCES credit_notes (id), "
                + "CONSTRAINT fk_credit_note_refunds_bank FOREIGN KEY (bank_account_id) "
                + "REFERENCES chart_of_accounts (id))");
        createIndexIfMissing(connection, "idx_credit_note_refunds_note",
                "credit_note_refunds", "credit_note_id");
        createIndexIfMissing(connection, "idx_credit_note_refunds_company_date",
                "credit_note_refunds", "company_id, refund_date");
    }

    private void applyCreditNoteAllocations(Connection connection) throws SQLException {
        String databaseProduct = connection.getMetaData().getDatabaseProductName()
                .toLowerCase(Locale.ROOT);
        boolean sqlite = databaseProduct.contains("sqlite");
        String idDefinition = sqlite ? "INTEGER NOT NULL PRIMARY KEY"
                : "BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY";
        String idType = sqlite ? "INTEGER" : "BIGINT";
        String dateTimeType = sqlite ? "DATETIME" : "DATETIME(6)";
        execute(connection, "CREATE TABLE IF NOT EXISTS credit_note_allocations ("
                + "id " + idDefinition + ", "
                + "company_id " + idType + " NOT NULL, "
                + "credit_note_id " + idType + " NOT NULL, "
                + "target_invoice_id " + idType + " NOT NULL, "
                + "amount DECIMAL(19, 2) NOT NULL, "
                + "allocation_date DATE NOT NULL, "
                + "reversal_date DATE NULL, "
                + "reversal_reason VARCHAR(1000) NULL, "
                + "created_at " + dateTimeType + " NOT NULL, "
                + "updated_at " + dateTimeType + " NOT NULL, "
                + "CONSTRAINT fk_credit_note_allocations_company FOREIGN KEY (company_id) "
                + "REFERENCES companies (id), "
                + "CONSTRAINT fk_credit_note_allocations_note FOREIGN KEY (credit_note_id) "
                + "REFERENCES credit_notes (id), "
                + "CONSTRAINT fk_credit_note_allocations_target FOREIGN KEY (target_invoice_id) "
                + "REFERENCES invoices (id))");
        createIndexIfMissing(connection, "idx_credit_note_allocations_note",
                "credit_note_allocations", "credit_note_id");
        createIndexIfMissing(connection, "idx_credit_note_allocations_target",
                "credit_note_allocations", "target_invoice_id");
        createIndexIfMissing(connection, "idx_credit_note_allocations_company_date",
                "credit_note_allocations", "company_id, allocation_date");
    }

    private void applyCustomerProfileFields(Connection connection) throws SQLException {
        if (!tableExists(connection, "customers")) {
            throw new SQLException("Cannot add customer profile columns because the customers table is missing.");
        }
        addColumnIfMissing(connection, "customers", "qst_number", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "company_name", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "title", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "first_name", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "middle_initial", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "last_name", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "job_title", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "main_phone", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "work_phone", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "mobile_phone", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "fax", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "website", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "secondary_email", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "cc_email", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "ship_to_address", "VARCHAR(1000) NULL");
        addColumnIfMissing(connection, "customers", "account_number", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "payment_terms", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "billing_rate_level", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "print_on_cheque_as", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "credit_limit", "DECIMAL(19, 2) NULL");
        addColumnIfMissing(connection, "customers", "tax_return_type", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "tax_reporting_period", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "tax_period_ending", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "tax_label", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "sales_tax_registration_number", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "customers", "sales_tax_account_id", "BIGINT NULL");
        addColumnIfMissing(connection, "customers", "purchase_tax_account_id", "BIGINT NULL");
        addColumnIfMissing(connection, "customers", "track_sales_tax_separately",
                "BOOLEAN NOT NULL DEFAULT FALSE");
        addColumnIfMissing(connection, "customers", "track_purchase_tax_separately",
                "BOOLEAN NOT NULL DEFAULT FALSE");
        addColumnIfMissing(connection, "customers", "tax_on_other_taxes", "BOOLEAN NOT NULL DEFAULT FALSE");
        addColumnIfMissing(connection, "customers", "tax_included_on_sales", "BOOLEAN NOT NULL DEFAULT FALSE");
        addColumnIfMissing(connection, "customers", "notes", "VARCHAR(2000) NULL");
        addColumnIfMissing(connection, "customers", "inactive", "BOOLEAN NOT NULL DEFAULT FALSE");
    }

    private void applyPaymentVendorAndDateFixes(Connection connection) throws SQLException {
        if (!tableExists(connection, "payments")) {
            throw new SQLException("Cannot add payment account columns because the payments table is missing.");
        }
        if (!tableExists(connection, "vendors")) {
            throw new SQLException("Cannot add vendor profile columns because the vendors table is missing.");
        }

        boolean sqlite = connection.getMetaData().getDatabaseProductName()
                .toLowerCase(Locale.ROOT).contains("sqlite");
        String accountReferenceType = sqlite
                ? "BIGINT NULL REFERENCES chart_of_accounts (id)"
                : "BIGINT NULL";
        addColumnIfMissing(connection, "payments", "ar_account_id", accountReferenceType);
        createIndexIfMissing(connection, "idx_payments_ar_account", "payments", "ar_account_id");

        addColumnIfMissing(connection, "vendors", "company_name", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "title", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "first_name", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "middle_initial", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "last_name", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "job_title", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "main_phone", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "work_phone", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "mobile_phone", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "fax", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "website", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "secondary_email", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "cc_email", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "ship_from_address", "VARCHAR(1000) NULL");
        addColumnIfMissing(connection, "vendors", "account_number", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "payment_terms", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "billing_rate_level", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "print_on_cheque_as", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "credit_limit", "DECIMAL(19, 2) NULL");
        addColumnIfMissing(connection, "vendors", "tax_agency", "BOOLEAN NOT NULL DEFAULT FALSE");
        addColumnIfMissing(connection, "vendors", "tax_return_type", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "tax_reporting_period", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "tax_period_ending", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "tax_label", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "sales_tax_registration_number", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "sales_tax_account_id", accountReferenceType);
        addColumnIfMissing(connection, "vendors", "purchase_tax_account_id", accountReferenceType);
        addColumnIfMissing(connection, "vendors", "track_sales_tax_separately",
                "BOOLEAN NOT NULL DEFAULT FALSE");
        addColumnIfMissing(connection, "vendors", "track_purchase_tax_separately",
                "BOOLEAN NOT NULL DEFAULT FALSE");
        addColumnIfMissing(connection, "vendors", "tax_on_other_taxes", "BOOLEAN NOT NULL DEFAULT FALSE");
        addColumnIfMissing(connection, "vendors", "tax_included_on_expenses", "BOOLEAN NOT NULL DEFAULT FALSE");
        addColumnIfMissing(connection, "vendors", "default_expense_account1_id", accountReferenceType);
        addColumnIfMissing(connection, "vendors", "default_expense_account2_id", accountReferenceType);
        addColumnIfMissing(connection, "vendors", "default_expense_account3_id", accountReferenceType);
        addColumnIfMissing(connection, "vendors", "vendor_type", "VARCHAR(255) NULL");
        addColumnIfMissing(connection, "vendors", "custom_fields", "VARCHAR(2000) NULL");
        addColumnIfMissing(connection, "vendors", "inactive", "BOOLEAN NOT NULL DEFAULT FALSE");

        if (!sqlite) {
            ensureForeignKey(connection, "payments", "ar_account_id", "chart_of_accounts",
                    "fk_payments_ar_account");
            ensureForeignKey(connection, "vendors", "sales_tax_account_id", "chart_of_accounts",
                    "fk_vendors_sales_tax_account");
            ensureForeignKey(connection, "vendors", "purchase_tax_account_id", "chart_of_accounts",
                    "fk_vendors_purchase_tax_account");
            ensureForeignKey(connection, "vendors", "default_expense_account1_id", "chart_of_accounts",
                    "fk_vendors_default_expense_account1");
            ensureForeignKey(connection, "vendors", "default_expense_account2_id", "chart_of_accounts",
                    "fk_vendors_default_expense_account2");
            ensureForeignKey(connection, "vendors", "default_expense_account3_id", "chart_of_accounts",
                    "fk_vendors_default_expense_account3");
        } else {
            createIndexIfMissing(connection, "idx_vendors_sales_tax_account",
                    "vendors", "sales_tax_account_id");
            createIndexIfMissing(connection, "idx_vendors_purchase_tax_account",
                    "vendors", "purchase_tax_account_id");
            createIndexIfMissing(connection, "idx_vendors_default_expense_account1",
                    "vendors", "default_expense_account1_id");
            createIndexIfMissing(connection, "idx_vendors_default_expense_account2",
                    "vendors", "default_expense_account2_id");
            createIndexIfMissing(connection, "idx_vendors_default_expense_account3",
                    "vendors", "default_expense_account3_id");
        }

        if (sqlite) normalizeLegacySqliteDates(connection);
    }

    private void normalizeLegacySqliteDates(Connection connection) throws SQLException {
        if (!isSqlite(connection)) {
            return;
        }
        for (SqliteDateColumn dateColumn : SQLITE_DATE_COLUMNS) {
            normalizeSqliteDateColumn(connection, dateColumn.table(), dateColumn.column());
        }
    }

    private void convertLegacySqliteDateStorage(Connection connection) throws SQLException {
        if (!isSqlite(connection)) {
            return;
        }
        for (SqliteDateColumn dateColumn : SQLITE_DATE_COLUMNS) {
            convertSqliteDateColumnToJdbcStorage(connection, dateColumn.table(), dateColumn.column());
        }
    }

    private boolean isSqlite(Connection connection) throws SQLException {
        return connection.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT).contains("sqlite");
    }

    private void normalizeSqliteDateColumn(Connection connection, String table, String column)
            throws SQLException {
        if (!tableExists(connection, table) || !columnExists(connection, table, column)) {
            return;
        }
        execute(connection, "UPDATE " + table + " SET " + column
                + " = substr(" + column + ", 1, 10) || ' 00:00:00.000' "
                + "WHERE typeof(" + column + ") = 'text' "
                + "AND substr(" + column + ", 5, 1) = '-' "
                + "AND substr(" + column + ", 8, 1) = '-' "
                + "AND (length(trim(" + column + ")) = 10 OR substr(" + column + ", 11, 1) = 'T')");
    }

    private void convertSqliteDateColumnToJdbcStorage(Connection connection, String table, String column)
            throws SQLException {
        if (!tableExists(connection, table) || !columnExists(connection, table, column)) {
            return;
        }

        List<SqliteDateValue> values = new ArrayList<>();
        String selectSql = "SELECT rowid, " + column + " FROM " + table
                + " WHERE typeof(" + column + ") = 'text'";
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(selectSql)) {
            while (rows.next()) {
                String text = rows.getString(2).trim();
                try {
                    values.add(new SqliteDateValue(rows.getLong(1),
                            LocalDate.parse(text.substring(0, 10))));
                } catch (RuntimeException exception) {
                    throw new SQLException("Invalid SQLite DATE value in " + table + "." + column, exception);
                }
            }
        }

        String updateSql = "UPDATE " + table + " SET " + column + " = ? WHERE rowid = ?";
        try (PreparedStatement update = connection.prepareStatement(updateSql)) {
            for (SqliteDateValue value : values) {
                update.setDate(1, Date.valueOf(value.date()));
                update.setLong(2, value.rowId());
                update.addBatch();
            }
            update.executeBatch();
        }
    }

    private boolean tableExists(Connection connection, String table) throws SQLException {
        if (isSqlite(connection)) {
            return findTableName(connection, table) != null;
        }
        try (ResultSet tables = connection.getMetaData().getTables(connection.getCatalog(), null, "%",
                new String[]{"TABLE"})) {
            while (tables.next()) {
                if (table.equalsIgnoreCase(tables.getString("TABLE_NAME"))) {
                    return true;
                }
            }
        }
        return false;
    }

    private void addColumnIfMissing(Connection connection, String table, String column, String definition)
            throws SQLException {
        if (!columnExists(connection, table, column)) {
            execute(connection, "ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
        }
    }

    private void createIndexIfMissing(Connection connection, String index, String table, String columns)
            throws SQLException {
        String actualTable = findTableName(connection, table);
        if (actualTable == null) {
            return;
        }
        try (ResultSet indexes = connection.getMetaData().getIndexInfo(
                connection.getCatalog(), null, actualTable, false, false)) {
            while (indexes.next()) {
                if (index.equalsIgnoreCase(indexes.getString("INDEX_NAME"))) {
                    return;
                }
            }
        }
        execute(connection, "CREATE INDEX " + index + " ON " + table + " (" + columns + ")");
    }

    private void ensureForeignKey(Connection connection, String table, String column, String targetTable,
                                  String constraint) throws SQLException {
        String actualTable = findTableName(connection, table);
        if (actualTable == null) {
            return;
        }
        try (ResultSet keys = connection.getMetaData().getImportedKeys(
                connection.getCatalog(), null, actualTable)) {
            while (keys.next()) {
                if (column.equalsIgnoreCase(keys.getString("FKCOLUMN_NAME"))
                        && targetTable.equalsIgnoreCase(keys.getString("PKTABLE_NAME"))) {
                    return;
                }
            }
        }
        execute(connection, "ALTER TABLE " + table + " ADD CONSTRAINT " + constraint
                + " FOREIGN KEY (" + column + ") REFERENCES " + targetTable + " (id)");
    }

    private String findTableName(Connection connection, String table) throws SQLException {
        if (isSqlite(connection)) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT name FROM sqlite_master WHERE type = 'table' AND name = ? COLLATE NOCASE")) {
                statement.setString(1, table);
                try (ResultSet tables = statement.executeQuery()) {
                    return tables.next() ? tables.getString("name") : null;
                }
            }
        }
        try (ResultSet tables = connection.getMetaData().getTables(connection.getCatalog(), null, "%",
                new String[]{"TABLE"})) {
            while (tables.next()) {
                String actualName = tables.getString("TABLE_NAME");
                if (table.equalsIgnoreCase(actualName)) {
                    return actualName;
                }
            }
        }
        return null;
    }

    private boolean hasShortIdIndex(Connection connection) throws SQLException {
        if (isSqlite(connection)) {
            String escapedTable = "app_users";
            try (Statement statement = connection.createStatement();
                 ResultSet indexes = statement.executeQuery("PRAGMA index_list(\"" + escapedTable + "\")")) {
                while (indexes.next()) {
                    if ("uk_app_users_short_id".equalsIgnoreCase(indexes.getString("name"))
                            && indexes.getInt("unique") == 1) {
                        return true;
                    }
                }
            }
            return false;
        }
        var metadata = connection.getMetaData();
        try (ResultSet tables = metadata.getTables(connection.getCatalog(), null, "%", new String[]{"TABLE"})) {
            while (tables.next()) {
                if ("app_users".equalsIgnoreCase(tables.getString("TABLE_NAME"))) {
                    try (ResultSet indexes = metadata.getIndexInfo(
                            connection.getCatalog(), tables.getString("TABLE_SCHEM"),
                            tables.getString("TABLE_NAME"), false, false)) {
                        while (indexes.next()) {
                            if ("uk_app_users_short_id".equalsIgnoreCase(indexes.getString("INDEX_NAME"))
                                    && "short_id".equalsIgnoreCase(indexes.getString("COLUMN_NAME"))
                                    && !indexes.getBoolean("NON_UNIQUE")) {
                                return true;
                            }
                        }
                    }
                }
            }
        }
        return false;
    }

    private void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private List<VersionEntry> versionHistory(String currentVersion, SchemaVersion parsedCurrent) {
        List<VersionEntry> versions = new ArrayList<>();
        versions.add(new VersionEntry(
                BASELINE_VERSION.toString(),
                "database.schema.version.baseline.title",
                "database.schema.version.baseline.description",
                parsedCurrent != null && parsedCurrent.equals(BASELINE_VERSION),
                parsedCurrent != null && parsedCurrent.compareTo(BASELINE_VERSION) >= 0,
                false));
        for (SchemaMigration migration : MIGRATIONS) {
            boolean applied = parsedCurrent != null
                    && parsedCurrent.compareTo(migration.version()) >= 0;
            versions.add(new VersionEntry(
                    migration.version().toString(),
                    migration.titleKey(),
                    migration.descriptionKey(),
                    parsedCurrent != null && parsedCurrent.equals(migration.version()),
                    applied,
                    migration.requiresBackup()));
        }
        boolean versionKnown = parsedCurrent != null && (parsedCurrent.equals(BASELINE_VERSION)
                || MIGRATIONS.stream().anyMatch(migration -> migration.version().equals(parsedCurrent)));
        if (!versionKnown) {
            versions.add(new VersionEntry(currentVersion, "database.schema.version.unrecognized.title",
                    "database.schema.version.unrecognized.description",
                    true, false, true));
        }
        return List.copyOf(versions);
    }

    private SchemaVersion latestVersion() {
        return MIGRATIONS.stream()
                .map(SchemaMigration::version)
                .max(Comparator.naturalOrder())
                .orElse(BASELINE_VERSION);
    }

    public record SchemaMigration(
            SchemaVersion version,
            String titleKey,
            String descriptionKey,
            String resource,
            boolean requiresBackup,
            String idempotencyTable,
            String idempotencyColumn) {
        public SchemaMigration(SchemaVersion version, String titleKey, String descriptionKey, String resource,
                              boolean requiresBackup) {
            this(version, titleKey, descriptionKey, resource, requiresBackup, null, null);
        }

        private boolean columnAlreadyExists() {
            return idempotencyTable != null && idempotencyColumn != null;
        }
    }

    public record VersionEntry(
            String version,
            String titleKey,
            String descriptionKey,
            boolean current,
            boolean applied,
            boolean requiresBackup) {
    }

    public record Status(
            String currentVersion,
            String latestVersion,
            List<VersionEntry> versions,
            List<SchemaMigration> pendingMigrations,
            boolean migrationPossible,
            boolean upToDate,
            String issue) {

        public boolean updateAvailable() {
            return !upToDate && migrationPossible && !pendingMigrations.isEmpty();
        }

        public boolean requiresBackup() {
            return pendingMigrations.stream().anyMatch(SchemaMigration::requiresBackup);
        }
    }

    private record SqliteDateColumn(String table, String column) {
    }

    private record SqliteDateValue(long rowId, LocalDate date) {
    }
}
