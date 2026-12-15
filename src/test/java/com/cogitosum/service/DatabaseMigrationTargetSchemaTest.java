package com.cogitosum.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.sql.Connection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabaseMigrationTargetSchemaTest {

    @TempDir
    Path tempDir;

    @Test
    void createsCurrentSqliteSchemaAndVersionLedgerForMigrationTarget() throws Exception {
        DataSource dataSource = sqliteDataSource(tempDir.resolve("migration-target.sqlite"));
        DatabaseSchemaVersionService versionService = new DatabaseSchemaVersionService(dataSource);
        DatabaseSchemaResetService resetService =
                new DatabaseSchemaResetService(dataSource, versionService);

        try (Connection connection = dataSource.getConnection()) {
            assertEquals(0, resetService.recreateSchema(connection));
            assertTrue(versionService.applyPendingMigrations(connection).upToDate());
            try (var statement = connection.createStatement()) {
                statement.executeQuery("SELECT qst_number, account_number, credit_limit, "
                        + "sales_tax_account_id, purchase_tax_account_id, inactive FROM customers");
                statement.executeQuery("SELECT ar_account_id FROM payments");
                statement.executeQuery("SELECT company_name, account_number, tax_agency, "
                        + "sales_tax_account_id, default_expense_account1_id, custom_fields, inactive FROM vendors");
                statement.executeQuery("SELECT company_id, name, account_number, currency, institution_type "
                        + "FROM investment_institutions");
                statement.executeQuery("SELECT institution_id, snapshot_date, snapshot_source "
                        + "FROM investment_snapshots");
                statement.executeQuery("SELECT snapshot_id, symbol, quantity, market_value "
                        + "FROM investment_positions");
                statement.executeQuery("SELECT from_institution_id, to_institution_id, transfer_date, amount "
                        + "FROM investment_transfers");
            }
        }
    }

    @Test
    void resetDropsCustomTablesAndRecreatesTheTemporaryPreviewSchema() throws Exception {
        DataSource dataSource = sqliteDataSource(tempDir.resolve("custom-reset.sqlite"));
        try (Connection connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE custom_data (id INTEGER PRIMARY KEY, value TEXT)");
            statement.execute("INSERT INTO custom_data (id, value) VALUES (1, 'custom')");
        }
        DatabaseSchemaResetService resetService = new DatabaseSchemaResetService(
                dataSource, new DatabaseSchemaVersionService(dataSource));

        try (Connection connection = dataSource.getConnection()) {
            assertTrue(resetService.recreateSchema(connection) > 0);
            try (var statement = connection.createStatement()) {
                try (var customTable = statement.executeQuery(
                        "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'custom_data'")) {
                    customTable.next();
                    assertEquals(0, customTable.getInt(1));
                }
                statement.executeQuery("SELECT token_hash, encrypted_package FROM migration_import_previews");
            }
        }
    }

    private DriverManagerDataSource sqliteDataSource(Path path) {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.sqlite.JDBC");
        dataSource.setUrl("jdbc:sqlite:" + path);
        return dataSource;
    }
}
