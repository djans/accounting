package com.cogitosum.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.sqlite.SQLiteDataSource;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaxReturnLineMappingMigrationTest {

    @TempDir
    Path tempDir;

    @Test
    void startupSchemaMigrationsAvoidEnumeratingAllSqliteTables() throws Exception {
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl("jdbc:sqlite:" + tempDir.resolve("startup.sqlite"));
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.execute("CREATE TABLE tax_items (id INTEGER PRIMARY KEY)");
        jdbcTemplate.execute("CREATE TABLE bills (id INTEGER PRIMARY KEY)");
        jdbcTemplate.execute("CREATE TABLE app_users (id INTEGER PRIMARY KEY, company_id INTEGER, "
                + "role VARCHAR(32) NOT NULL, full_name VARCHAR(255), email VARCHAR(255), short_id VARCHAR(7))");
        jdbcTemplate.execute("CREATE TABLE user_company_memberships (user_id INTEGER NOT NULL, "
                + "company_id INTEGER NOT NULL, role VARCHAR(32) NOT NULL DEFAULT 'AUDITOR', "
                + "PRIMARY KEY (user_id, company_id))");
        jdbcTemplate.update("INSERT INTO app_users (id, company_id, role, full_name, email) "
                + "VALUES (1, 7, 'ADMIN', 'Daniel Jans', 'daniel@example.test')");
        for (int index = 0; index < 510; index++) {
            jdbcTemplate.execute("CREATE TABLE custom_table_" + index + " (id INTEGER PRIMARY KEY)");
        }
        jdbcTemplate.update("INSERT INTO custom_table_0 (id) VALUES (42)");

        new TaxReturnLineMappingMigration(jdbcTemplate).run();
        new CompanyMembershipMigration(jdbcTemplate).run();
        new com.cogitosum.service.UserShortIdService(jdbcTemplate).assignMissingShortIds();

        List<String> taxColumns = jdbcTemplate.query("PRAGMA table_info(\"tax_items\")",
                (resultSet, rowNumber) -> resultSet.getString("name"));
        List<String> billColumns = jdbcTemplate.query("PRAGMA table_info(\"bills\")",
                (resultSet, rowNumber) -> resultSet.getString("name"));
        assertTrue(taxColumns.containsAll(List.of("sales_return_line", "purchase_return_line")));
        assertTrue(billColumns.contains("tax_regime"));
        assertEquals("ADMIN", jdbcTemplate.queryForObject(
                "SELECT role FROM user_company_memberships WHERE user_id = 1", String.class));
        assertEquals("JAND001", jdbcTemplate.queryForObject(
                "SELECT short_id FROM app_users WHERE id = 1", String.class));
        assertEquals(42, jdbcTemplate.queryForObject("SELECT id FROM custom_table_0", Integer.class));
    }
}
