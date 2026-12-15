package com.cogitosum.repository.jdbc;

import com.cogitosum.entity.Company;
import com.cogitosum.entity.UserRole;
import com.cogitosum.repository.CompanyMembershipRepository.Member;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.sqlite.SQLiteDataSource;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JdbcCompanyMembershipRepositoryTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void loadsPostedJournalEditingSettingForAccessibleCompanies() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:company-membership-" + java.util.UUID.randomUUID()
                + ";DB_CLOSE_DELAY=-1");
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.execute("""
                CREATE TABLE companies (
                    id BIGINT PRIMARY KEY, name VARCHAR(100), legal_name VARCHAR(100),
                    email VARCHAR(100), phone VARCHAR(30), address VARCHAR(100),
                    city VARCHAR(50), province VARCHAR(50), postal_code VARCHAR(20),
                    country VARCHAR(50), business_number VARCHAR(50), gst_number VARCHAR(50),
                    qst_number VARCHAR(50), currency VARCHAR(3), default_tax_province VARCHAR(2),
                    fiscal_year_start_month INT, posted_journal_editing_enabled BOOLEAN NOT NULL,
                    created_at TIMESTAMP NOT NULL, updated_at TIMESTAMP NOT NULL
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE user_company_memberships (user_id BIGINT, company_id BIGINT)
                """);
        jdbcTemplate.update("""
                INSERT INTO companies (
                    id, name, legal_name, email, phone, address, city, province, postal_code,
                    country, currency, default_tax_province, fiscal_year_start_month,
                    posted_journal_editing_enabled, created_at, updated_at
                ) VALUES (1, 'Company', 'Company Ltd', 'company@example.test', '555-0100', '1 Main St',
                    'Ottawa', 'ON', 'K1A 0B1', 'Canada', 'CAD', 'ON', 1, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbcTemplate.update(
                "INSERT INTO user_company_memberships (user_id, company_id) VALUES (7, 1)");

        List<Company> companies = new JdbcCompanyMembershipRepository(jdbcTemplate).findCompaniesByUserId(7L);

        assertTrue(companies.getFirst().isPostedJournalEditingEnabled());
    }

    @Test
    void loadsCompanyUsersFromSqliteWhenDatabaseHasManyCustomTables() {
        SQLiteDataSource dataSource = new SQLiteDataSource();
        String databasePath = temporaryDirectory.resolve("company-users.sqlite")
                .toString().replace('\\', '/');
        dataSource.setUrl("jdbc:sqlite:" + databasePath);
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.execute("""
                CREATE TABLE app_users (
                    id INTEGER PRIMARY KEY, full_name VARCHAR(255), email VARCHAR(255),
                    enabled BOOLEAN NOT NULL, role VARCHAR(32), short_id VARCHAR(7)
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE user_company_memberships (
                    user_id INTEGER NOT NULL, company_id INTEGER NOT NULL, role VARCHAR(32),
                    PRIMARY KEY (user_id, company_id)
                )
                """);
        jdbcTemplate.update("""
                INSERT INTO app_users (id, full_name, email, enabled, role, short_id)
                VALUES (1, 'Daniel Jans', 'daniel@example.test', 1, 'ADMIN', 'JAND001')
                """);
        jdbcTemplate.update("""
                INSERT INTO user_company_memberships (user_id, company_id, role)
                VALUES (1, 7, 'ADMIN')
                """);
        for (int index = 0; index < 510; index++) {
            jdbcTemplate.execute("CREATE TABLE custom_table_" + index + " (id INTEGER PRIMARY KEY)");
        }

        List<Member> members = new JdbcCompanyMembershipRepository(jdbcTemplate).findMembersByCompanyId(7L);

        assertEquals(1, members.size());
        assertEquals("Daniel Jans", members.getFirst().fullName());
        assertEquals(UserRole.ADMIN, members.getFirst().role());
        assertEquals("JAND001", members.getFirst().shortId());
    }
}
