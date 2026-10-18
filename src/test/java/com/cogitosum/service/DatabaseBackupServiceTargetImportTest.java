package com.cogitosum.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.ObjectMapper;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class DatabaseBackupServiceTargetImportTest {

    @TempDir
    Path tempDir;

    private JdbcTemplate targetJdbc;
    private DataSource targetDataSource;
    private DatabaseBackupService service;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource sqliteTarget = new DriverManagerDataSource();
        sqliteTarget.setDriverClassName("org.sqlite.JDBC");
        sqliteTarget.setUrl("jdbc:sqlite:" + tempDir.resolve("target.sqlite"));
        targetDataSource = sqliteTarget;
        targetJdbc = new JdbcTemplate(targetDataSource);
        targetJdbc.execute("""
                CREATE TABLE migration_records (
                    id INTEGER PRIMARY KEY,
                    enabled BOOLEAN NOT NULL,
                    payload BLOB NOT NULL
                )
                """);

        DataSource unusedSource = mock(DataSource.class);
        service = new DatabaseBackupService(new JdbcTemplate(unusedSource), unusedSource,
                new ObjectMapper(), mock(EntityManager.class));
    }

    @Test
    void importsBooleanAndBinaryValuesIntoAnotherDatabase() throws Exception {
        byte[] backup = """
                {
                  "format": "cogitosum-accounting-backup",
                  "version": 1,
                  "tables": [{
                    "name": "migration_records",
                    "rows": [{"id": 1, "enabled": "AQ==", "payload": "AAE="}]
                  }]
                }
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8);

        assertEquals(1, service.importDatabaseInto(backup, targetJdbc.getDataSource()));

        assertEquals(Boolean.TRUE,
                targetJdbc.queryForObject("SELECT enabled FROM migration_records WHERE id = 1", Boolean.class));
        byte[] payload = targetJdbc.queryForObject(
                "SELECT payload FROM migration_records WHERE id = 1", byte[].class);
        assertArrayEquals(new byte[]{0, 1}, payload, java.util.Arrays.toString(payload));
    }

    @Test
    void migrationExportIncludesOnlyTablesPresentInTheTargetSchema() throws Exception {
        DriverManagerDataSource sourceDataSource = new DriverManagerDataSource();
        sourceDataSource.setDriverClassName("org.sqlite.JDBC");
        sourceDataSource.setUrl("jdbc:sqlite:" + tempDir.resolve("source.sqlite"));
        JdbcTemplate sourceJdbc = new JdbcTemplate(sourceDataSource);
        sourceJdbc.execute("""
                CREATE TABLE migration_records (
                    id INTEGER PRIMARY KEY,
                    enabled BOOLEAN NOT NULL,
                    payload BLOB NOT NULL,
                    payment_terms_days INTEGER
                )
                """);
        sourceJdbc.execute("CREATE TABLE legacy_records (id INTEGER PRIMARY KEY)");
        sourceJdbc.update("""
                INSERT INTO migration_records (id, enabled, payload, payment_terms_days)
                VALUES (1, TRUE, X'01', 30)
                """);
        sourceJdbc.update("INSERT INTO legacy_records (id) VALUES (7)");

        DatabaseBackupService migrationService = new DatabaseBackupService(
                sourceJdbc, sourceDataSource, new ObjectMapper(), mock(EntityManager.class));

        DatabaseBackupService.MigrationExport export =
                migrationService.exportDatabaseForMigration(targetDataSource);

        assertEquals(List.of("migration_records"), export.exportedTables());
        assertEquals(List.of("legacy_records"), export.skippedTables());
        assertEquals(List.of("migration_records.payment_terms_days"), export.skippedColumns());
        var migrationBackup = new ObjectMapper().readTree(export.content());
        assertEquals(1, migrationBackup.path("tables").size());
        assertFalse(migrationBackup.path("tables").get(0).path("rows").get(0)
                .has("payment_terms_days"));
        assertEquals(1, migrationService.importDatabaseInto(export.content(), targetDataSource));
        var fullBackup = new ObjectMapper().readTree(migrationService.exportDatabase());
        assertEquals(2, fullBackup.path("tables").size());
        assertEquals(30, fullBackup.findValue("payment_terms_days").intValue());
    }

    @Test
    void importsTimestampValuesIntoSqliteDatetimeColumns() throws Exception {
        DriverManagerDataSource timestampDataSource = new DriverManagerDataSource();
        timestampDataSource.setDriverClassName("org.sqlite.JDBC");
        timestampDataSource.setUrl("jdbc:sqlite:" + tempDir.resolve("timestamps.sqlite"));
        JdbcTemplate timestampJdbc = new JdbcTemplate(timestampDataSource);
        timestampJdbc.execute("""
                CREATE TABLE timestamp_records (
                    id INTEGER PRIMARY KEY,
                    local_time DATETIME NOT NULL,
                    offset_time DATETIME NOT NULL,
                    epoch_time DATETIME NOT NULL
                )
                """);

        Instant epochInstant = Instant.parse("2026-10-16T15:30:28.987Z");
        byte[] backup = """
                {
                  "format": "cogitosum-accounting-backup",
                  "version": 1,
                  "tables": [{
                    "name": "timestamp_records",
                    "rows": [{
                      "id": 1,
                      "local_time": "2026-10-16T08:30:28.987",
                      "offset_time": "2026-10-16T12:30:28.987Z",
                      "epoch_time": %d
                    }]
                  }]
                }
                """.formatted(epochInstant.toEpochMilli()).getBytes(java.nio.charset.StandardCharsets.UTF_8);

        assertEquals(1, service.importDatabaseInto(backup, timestampDataSource));

        Timestamp localTime = timestampJdbc.queryForObject(
                "SELECT local_time FROM timestamp_records WHERE id = 1", Timestamp.class);
        Timestamp offsetTime = timestampJdbc.queryForObject(
                "SELECT offset_time FROM timestamp_records WHERE id = 1", Timestamp.class);
        Timestamp epochTime = timestampJdbc.queryForObject(
                "SELECT epoch_time FROM timestamp_records WHERE id = 1", Timestamp.class);
        assertEquals(Timestamp.valueOf("2026-10-16 08:30:28.987"), localTime);
        assertEquals(Instant.parse("2026-10-16T12:30:28.987Z"), offsetTime.toInstant());
        assertEquals(epochInstant, epochTime.toInstant());
    }

    @Test
    void migratesSqliteDateValuesIntoMysqlCompatibleDateColumns() throws Exception {
        DriverManagerDataSource sqliteSource = new DriverManagerDataSource();
        sqliteSource.setDriverClassName("org.sqlite.JDBC");
        sqliteSource.setUrl("jdbc:sqlite:" + tempDir.resolve("sqlite-date-source.sqlite"));
        JdbcTemplate sourceJdbc = new JdbcTemplate(sqliteSource);
        sourceJdbc.execute("""
                CREATE TABLE date_records (
                    id INTEGER PRIMARY KEY,
                    invoice_date DATE NOT NULL
                )
                """);
        sourceJdbc.update("INSERT INTO date_records (id, invoice_date) VALUES (?, ?)",
                1, java.sql.Date.valueOf("2026-09-30"));

        DriverManagerDataSource mysqlCompatibleTarget = new DriverManagerDataSource();
        mysqlCompatibleTarget.setDriverClassName("org.h2.Driver");
        mysqlCompatibleTarget.setUrl("jdbc:h2:mem:sqlite_to_mysql_date;DB_CLOSE_DELAY=-1");
        JdbcTemplate targetDateJdbc = new JdbcTemplate(mysqlCompatibleTarget);
        targetDateJdbc.execute("""
                CREATE TABLE date_records (
                    id BIGINT PRIMARY KEY,
                    invoice_date DATE NOT NULL
                )
                """);

        DatabaseBackupService migrationService = new DatabaseBackupService(
                sourceJdbc, sqliteSource, new ObjectMapper(), mock(EntityManager.class));
        DatabaseBackupService.MigrationExport export =
                migrationService.exportDatabaseForMigration(mysqlCompatibleTarget);

        assertEquals(List.of("DATE_RECORDS"), export.exportedTables());
        assertEquals(1, migrationService.importDatabaseInto(export.content(), mysqlCompatibleTarget));
        assertEquals(java.sql.Date.valueOf("2026-09-30"),
                targetDateJdbc.queryForObject(
                        "SELECT invoice_date FROM date_records WHERE id = 1", java.sql.Date.class));
        assertEquals(1, targetDateJdbc.queryForObject(
                "SELECT COUNT(*) FROM date_records WHERE invoice_date BETWEEN ? AND ?",
                Integer.class,
                java.sql.Date.valueOf("2026-01-01"),
                java.sql.Date.valueOf("2026-10-16")));
    }

    @Test
    void migratesInvestmentRecordsBetweenSqliteAndMysqlCompatibleSchemasInBothDirections() throws Exception {
        DriverManagerDataSource sqliteSource = sqliteDataSource("investment-source.sqlite");
        DriverManagerDataSource mysqlCompatibleTarget = mysqlCompatibleDataSource("investment_mysql_target");
        createInvestmentSchema(sqliteSource);
        createInvestmentSchema(mysqlCompatibleTarget);
        insertInvestmentSample(sqliteSource);

        DatabaseBackupService sqliteExporter = new DatabaseBackupService(
                new JdbcTemplate(sqliteSource), sqliteSource, new ObjectMapper(), mock(EntityManager.class));
        var sqliteToMysql = sqliteExporter.exportDatabaseForMigration(mysqlCompatibleTarget);
        assertTrue(sqliteToMysql.exportedTables().stream()
                .anyMatch(name -> name.equalsIgnoreCase("investment_snapshots")));
        assertEquals(6, sqliteExporter.importDatabaseInto(sqliteToMysql.content(), mysqlCompatibleTarget));
        assertInvestmentData(mysqlCompatibleTarget);

        DriverManagerDataSource sqliteReturnTarget = sqliteDataSource("investment-return.sqlite");
        createInvestmentSchema(sqliteReturnTarget);
        DatabaseBackupService mysqlCompatibleExporter = new DatabaseBackupService(
                new JdbcTemplate(mysqlCompatibleTarget), mysqlCompatibleTarget,
                new ObjectMapper(), mock(EntityManager.class));
        var mysqlToSqlite = mysqlCompatibleExporter.exportDatabaseForMigration(sqliteReturnTarget);
        assertTrue(mysqlToSqlite.exportedTables().stream()
                .anyMatch(name -> name.equalsIgnoreCase("investment_transfers")));
        assertEquals(6, mysqlCompatibleExporter.importDatabaseInto(
                mysqlToSqlite.content(), sqliteReturnTarget));
        assertInvestmentData(sqliteReturnTarget);
    }

    @Test
    void importsIsoDateValuesWhenSqliteReportsDateAsVarchar() throws Exception {
        DriverManagerDataSource dateDataSource = new DriverManagerDataSource();
        dateDataSource.setDriverClassName("org.sqlite.JDBC");
        String jdbcUrl = "jdbc:sqlite:" + tempDir.resolve("dates.sqlite");
        dateDataSource.setUrl(jdbcUrl);
        JdbcTemplate dateJdbc = new JdbcTemplate(dateDataSource);
        dateJdbc.execute("""
                CREATE TABLE date_records (
                    id INTEGER PRIMARY KEY,
                    invoice_date DATE NOT NULL
                )
                """);

        try (var connection = dateDataSource.getConnection();
             var columns = connection.getMetaData().getColumns(null, null, "date_records", "invoice_date")) {
            assertTrue(columns.next());
            assertEquals(java.sql.Types.VARCHAR, columns.getInt("DATA_TYPE"));
            assertEquals("DATE", columns.getString("TYPE_NAME"));
        }

        long epochDate = java.sql.Date.valueOf("2026-10-01").getTime();
        byte[] backup = """
                {
                  "format": "cogitosum-accounting-backup",
                  "version": 1,
                  "tables": [{
                    "name": "date_records",
                    "rows": [
                      {"id": 1, "invoice_date": "2026-09-30T04:00:00.000Z"},
                      {"id": 2, "invoice_date": %d}
                    ]
                  }]
                }
                """.formatted(epochDate).getBytes(java.nio.charset.StandardCharsets.UTF_8);

        assertEquals(2, service.importDatabaseInto(backup, dateDataSource));
        assertEquals(java.sql.Date.valueOf("2026-09-30"),
                dateJdbc.queryForObject("SELECT invoice_date FROM date_records WHERE id = 1", java.sql.Date.class));
        assertEquals("integer",
                dateJdbc.queryForObject("SELECT typeof(invoice_date) FROM date_records WHERE id = 1", String.class));
        assertEquals("integer",
                dateJdbc.queryForObject("SELECT typeof(invoice_date) FROM date_records WHERE id = 2", String.class));
        assertEquals(2, dateJdbc.queryForObject(
                "SELECT COUNT(*) FROM date_records WHERE invoice_date BETWEEN ? AND ?",
                Integer.class,
                java.sql.Date.valueOf("2026-01-01"),
                java.sql.Date.valueOf("2026-10-16")));

        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.driver_class", "org.sqlite.JDBC")
                .applySetting("hibernate.connection.url", jdbcUrl)
                .applySetting("hibernate.dialect", "org.hibernate.community.dialect.SQLiteDialect")
                .applySetting("hibernate.hbm2ddl.auto", "none")
                .build();
        try (SessionFactory sessionFactory = new MetadataSources(registry)
                .addAnnotatedClass(SqliteDateRecord.class)
                .buildMetadata()
                .buildSessionFactory();
             var session = sessionFactory.openSession()) {
            SqliteDateRecord record = session.find(SqliteDateRecord.class, 1L);
            assertNotNull(record);
            assertEquals(LocalDate.parse("2026-09-30"), record.invoiceDate);
            SqliteDateRecord epochRecord = session.find(SqliteDateRecord.class, 2L);
            assertNotNull(epochRecord);
            assertEquals(LocalDate.parse("2026-10-01"), epochRecord.invoiceDate);
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    private DriverManagerDataSource sqliteDataSource(String filename) {
        DriverManagerDataSource source = new DriverManagerDataSource();
        source.setDriverClassName("org.sqlite.JDBC");
        source.setUrl("jdbc:sqlite:" + tempDir.resolve(filename).toString().replace('\\', '/'));
        return source;
    }

    private DriverManagerDataSource mysqlCompatibleDataSource(String databaseName) {
        DriverManagerDataSource source = new DriverManagerDataSource();
        source.setDriverClassName("org.h2.Driver");
        source.setUrl("jdbc:h2:mem:" + databaseName + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        return source;
    }

    private void createInvestmentSchema(DataSource dataSource) {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE TABLE companies (id BIGINT NOT NULL PRIMARY KEY)");
        jdbc.execute("""
                CREATE TABLE investment_institutions (
                    id BIGINT NOT NULL PRIMARY KEY, company_id BIGINT NOT NULL,
                    name VARCHAR(160) NOT NULL, account_number VARCHAR(80) NOT NULL,
                    currency VARCHAR(3) NOT NULL, address VARCHAR(1000),
                    institution_type VARCHAR(24) NOT NULL, created_at DATETIME NOT NULL,
                    FOREIGN KEY (company_id) REFERENCES companies (id)
                )
                """);
        jdbc.execute("""
                CREATE TABLE investment_snapshots (
                    id BIGINT NOT NULL PRIMARY KEY, company_id BIGINT NOT NULL,
                    institution_id BIGINT NOT NULL, snapshot_date DATE NOT NULL,
                    snapshot_source VARCHAR(12) NOT NULL, source_filename VARCHAR(255),
                    created_at DATETIME NOT NULL,
                    FOREIGN KEY (company_id) REFERENCES companies (id),
                    FOREIGN KEY (institution_id) REFERENCES investment_institutions (id)
                )
                """);
        jdbc.execute("""
                CREATE TABLE investment_positions (
                    id BIGINT NOT NULL PRIMARY KEY, snapshot_id BIGINT NOT NULL,
                    symbol VARCHAR(64) NOT NULL, description VARCHAR(255) NOT NULL,
                    quantity DECIMAL(24,8) NOT NULL, average_unit_cost DECIMAL(24,8) NOT NULL,
                    acquisition_value DECIMAL(19,2) NOT NULL, market_price DECIMAL(24,8) NOT NULL,
                    day_change_amount DECIMAL(19,2), day_change_percent DECIMAL(10,5),
                    market_value DECIMAL(19,2) NOT NULL, accrued_interest DECIMAL(19,2),
                    unrealized_gain DECIMAL(19,2), unrealized_gain_percent DECIMAL(10,5),
                    borrowing_value DECIMAL(19,2),
                    FOREIGN KEY (snapshot_id) REFERENCES investment_snapshots (id)
                )
                """);
        jdbc.execute("""
                CREATE TABLE investment_transfers (
                    id BIGINT NOT NULL PRIMARY KEY, company_id BIGINT NOT NULL,
                    from_institution_id BIGINT NOT NULL, to_institution_id BIGINT NOT NULL,
                    amount DECIMAL(19,2) NOT NULL, transfer_date DATE NOT NULL,
                    symbol VARCHAR(64), quantity DECIMAL(24,8), notes VARCHAR(1000),
                    created_at DATETIME NOT NULL,
                    FOREIGN KEY (company_id) REFERENCES companies (id),
                    FOREIGN KEY (from_institution_id) REFERENCES investment_institutions (id),
                    FOREIGN KEY (to_institution_id) REFERENCES investment_institutions (id)
                )
                """);
    }

    private void insertInvestmentSample(DataSource dataSource) {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO companies (id) VALUES (1)");
        jdbc.update("""
                INSERT INTO investment_institutions
                    (id, company_id, name, account_number, currency, institution_type, created_at)
                VALUES (11, 1, 'Broker A', 'A-11', 'CAD', 'BROKERAGE', ?),
                       (12, 1, 'Broker B', 'B-12', 'CAD', 'BROKERAGE', ?)
                """, Timestamp.from(Instant.parse("2026-10-18T14:30:00Z")),
                Timestamp.from(Instant.parse("2026-10-18T14:30:00Z")));
        jdbc.update("""
                INSERT INTO investment_snapshots
                    (id, company_id, institution_id, snapshot_date, snapshot_source, created_at)
                VALUES (21, 1, 11, ?, 'CSV', ?)
                """, java.sql.Date.valueOf("2026-10-18"),
                Timestamp.from(Instant.parse("2026-10-18T14:30:00Z")));
        jdbc.update("""
                INSERT INTO investment_positions
                    (id, snapshot_id, symbol, description, quantity, average_unit_cost,
                     acquisition_value, market_price, day_change_amount, day_change_percent,
                     market_value, accrued_interest, unrealized_gain, unrealized_gain_percent, borrowing_value)
                VALUES (31, 21, 'ABC', 'Example holding', 2, 10.125, 20.25, 11.0,
                        1.00, 0.5, 22.00, 0, 1.75, 8.64, 0)
                """);
        jdbc.update("""
                INSERT INTO investment_transfers
                    (id, company_id, from_institution_id, to_institution_id, amount,
                     transfer_date, symbol, quantity, notes, created_at)
                VALUES (41, 1, 11, 12, 22.00, ?, 'ABC', 2, 'Transfer reference', ?)
                """, java.sql.Date.valueOf("2026-10-19"),
                Timestamp.from(Instant.parse("2026-10-19T14:30:00Z")));
    }

    private void assertInvestmentData(DataSource dataSource) {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        assertEquals("BROKERAGE", jdbc.queryForObject(
                "SELECT institution_type FROM investment_institutions WHERE id = 11", String.class));
        assertEquals("ABC", jdbc.queryForObject(
                "SELECT symbol FROM investment_positions WHERE id = 31", String.class));
        assertEquals(0, jdbc.queryForObject(
                "SELECT market_value FROM investment_positions WHERE id = 31", java.math.BigDecimal.class)
                .compareTo(new java.math.BigDecimal("22.00")));
        assertEquals(java.sql.Date.valueOf("2026-10-18"), jdbc.queryForObject(
                "SELECT snapshot_date FROM investment_snapshots WHERE id = 21", java.sql.Date.class));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM investment_snapshots WHERE snapshot_date BETWEEN ? AND ?",
                Integer.class, java.sql.Date.valueOf("2026-10-01"), java.sql.Date.valueOf("2026-10-31")));
        assertEquals(java.sql.Date.valueOf("2026-10-19"), jdbc.queryForObject(
                "SELECT transfer_date FROM investment_transfers WHERE id = 41", java.sql.Date.class));
    }

    @Test
    void rejectsUnknownColumnsBeforeClearingDestinationRows() throws Exception {
        targetJdbc.update("INSERT INTO migration_records (id, enabled, payload) VALUES (1, TRUE, X'01')");
        byte[] backup = """
                {
                  "format": "cogitosum-accounting-backup",
                  "version": 1,
                  "tables": [{
                    "name": "migration_records",
                    "rows": [{"id": 2, "enabled": true, "payload": "AQ==", "unknown": "value"}]
                  }]
                }
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8);

        assertThrows(IllegalArgumentException.class,
                () -> service.importDatabaseInto(backup, targetJdbc.getDataSource()));

        assertEquals(1, targetJdbc.queryForObject(
                "SELECT COUNT(*) FROM migration_records WHERE id = 1", Integer.class));
    }

    @Entity(name = "SqliteDateRecord")
    @Table(name = "date_records")
    static class SqliteDateRecord {
        @Id
        private Long id;

        @Column(name = "invoice_date")
        private LocalDate invoiceDate;

        protected SqliteDateRecord() {
        }
    }
}
