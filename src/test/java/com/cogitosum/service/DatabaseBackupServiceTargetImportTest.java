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
import tools.jackson.databind.node.ObjectNode;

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
    void excludesTemporaryMigrationPreviewsAndClearsThemAtTheDestination() throws Exception {
        DriverManagerDataSource sourceDataSource = sqliteDataSource("preview-source.sqlite");
        JdbcTemplate sourceJdbc = new JdbcTemplate(sourceDataSource);
        sourceJdbc.execute("""
                CREATE TABLE migration_records (
                    id INTEGER PRIMARY KEY,
                    enabled BOOLEAN NOT NULL,
                    payload BLOB NOT NULL
                )
                """);
        sourceJdbc.execute("""
                CREATE TABLE migration_import_previews (
                    token_hash CHAR(64) PRIMARY KEY,
                    requested_by VARCHAR(255) NOT NULL,
                    company_id BIGINT NOT NULL,
                    expires_at_epoch BIGINT NOT NULL,
                    encrypted_package BLOB NOT NULL
                )
                """);
        sourceJdbc.update("INSERT INTO migration_records (id, enabled, payload) VALUES (1, TRUE, X'01')");
        sourceJdbc.update("""
                INSERT INTO migration_import_previews
                    (token_hash, requested_by, company_id, expires_at_epoch, encrypted_package)
                VALUES ('source-token', 'admin', 1, 2000000000, X'01')
                """);
        targetJdbc.execute("""
                CREATE TABLE migration_import_previews (
                    token_hash CHAR(64) PRIMARY KEY,
                    requested_by VARCHAR(255) NOT NULL,
                    company_id BIGINT NOT NULL,
                    expires_at_epoch BIGINT NOT NULL,
                    encrypted_package BLOB NOT NULL
                )
                """);
        targetJdbc.update("""
                INSERT INTO migration_import_previews
                    (token_hash, requested_by, company_id, expires_at_epoch, encrypted_package)
                VALUES ('target-token', 'admin', 1, 2000000000, X'02')
                """);

        DatabaseBackupService exporter = new DatabaseBackupService(
                sourceJdbc, sourceDataSource, new ObjectMapper(), mock(EntityManager.class));
        DatabaseBackupService.MigrationExport export =
                exporter.exportDatabaseForMigration(targetDataSource);
        var backup = new ObjectMapper().readTree(export.content());

        assertEquals(List.of("migration_records"), export.exportedTables());
        assertFalse(backup.path("tables").toString().contains("migration_import_previews"));
        assertEquals(1, exporter.importDatabaseInto(export.content(), targetDataSource));
        assertEquals(0, targetJdbc.queryForObject(
                "SELECT COUNT(*) FROM migration_import_previews", Integer.class));

        targetJdbc.update("""
                INSERT INTO migration_import_previews
                    (token_hash, requested_by, company_id, expires_at_epoch, encrypted_package)
                VALUES ('restore-token', 'admin', 1, 2000000000, X'03')
                """);
        DatabaseBackupService restorer = new DatabaseBackupService(
                targetJdbc, targetDataSource, new ObjectMapper(), mock(EntityManager.class));
        assertEquals(1, restorer.importDatabase(export.content()));
        assertEquals(0, targetJdbc.queryForObject(
                "SELECT COUNT(*) FROM migration_import_previews", Integer.class));
    }

    @Test
    void fullRestoreRejectsAnOmittedTableBeforeClearingAnyRows() throws Exception {
        DriverManagerDataSource source = sqliteDataSource("complete-backup-source.sqlite");
        JdbcTemplate sourceJdbc = new JdbcTemplate(source);
        sourceJdbc.execute("CREATE TABLE migration_records (id INTEGER PRIMARY KEY, value TEXT NOT NULL)");
        sourceJdbc.execute("CREATE TABLE second_records (id INTEGER PRIMARY KEY, value TEXT NOT NULL)");
        sourceJdbc.update("INSERT INTO migration_records (id, value) VALUES (1, 'keep')");
        sourceJdbc.update("INSERT INTO second_records (id, value) VALUES (2, 'also keep')");
        DatabaseBackupService backupService = new DatabaseBackupService(
                sourceJdbc, source, new ObjectMapper(), mock(EntityManager.class));

        ObjectNode incomplete = (ObjectNode) new ObjectMapper().readTree(backupService.exportDatabase());
        tools.jackson.databind.node.ArrayNode tables =
                (tools.jackson.databind.node.ArrayNode) incomplete.path("tables");
        int omittedIndex = -1;
        for (int index = 0; index < tables.size(); index++) {
            if ("second_records".equals(tables.get(index).path("name").asText())) {
                omittedIndex = index;
                break;
            }
        }
        assertTrue(omittedIndex >= 0);
        tables.remove(omittedIndex);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> backupService.importDatabase(new ObjectMapper().writeValueAsBytes(incomplete)));

        assertTrue(exception.getMessage().contains("integrity manifest"));
        assertEquals(1, sourceJdbc.queryForObject(
                "SELECT COUNT(*) FROM migration_records WHERE id = 1", Integer.class));
        assertEquals(1, sourceJdbc.queryForObject(
                "SELECT COUNT(*) FROM second_records WHERE id = 2", Integer.class));
    }

    @Test
    void rejectsModifiedBackupRowsBeforeClearingAnyData() throws Exception {
        DriverManagerDataSource source = sqliteDataSource("tampered-backup-source.sqlite");
        JdbcTemplate sourceJdbc = new JdbcTemplate(source);
        sourceJdbc.execute("CREATE TABLE migration_records (id INTEGER PRIMARY KEY, value TEXT NOT NULL)");
        sourceJdbc.update("INSERT INTO migration_records (id, value) VALUES (1, 'keep')");
        DatabaseBackupService backupService = new DatabaseBackupService(
                sourceJdbc, source, new ObjectMapper(), mock(EntityManager.class));

        ObjectNode tampered = (ObjectNode) new ObjectMapper().readTree(backupService.exportDatabase());
        ((ObjectNode) tampered.path("tables").get(0).path("rows").get(0)).put("value", "changed");

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> backupService.importDatabase(new ObjectMapper().writeValueAsBytes(tampered)));

        assertTrue(exception.getMessage().contains("integrity check failed"));
        assertEquals("keep", sourceJdbc.queryForObject(
                "SELECT value FROM migration_records WHERE id = 1", String.class));
    }

    @Test
    void rejectsLegacyFullBackupWithMissingTableBeforeClearingRows() throws Exception {
        DriverManagerDataSource source = sqliteDataSource("legacy-complete-backup-source.sqlite");
        JdbcTemplate sourceJdbc = new JdbcTemplate(source);
        sourceJdbc.execute("CREATE TABLE migration_records (id INTEGER PRIMARY KEY, value TEXT NOT NULL)");
        sourceJdbc.execute("CREATE TABLE second_records (id INTEGER PRIMARY KEY, value TEXT NOT NULL)");
        sourceJdbc.update("INSERT INTO migration_records (id, value) VALUES (1, 'keep')");
        sourceJdbc.update("INSERT INTO second_records (id, value) VALUES (2, 'also keep')");
        DatabaseBackupService backupService = new DatabaseBackupService(
                sourceJdbc, source, new ObjectMapper(), mock(EntityManager.class));
        ObjectNode legacy = (ObjectNode) new ObjectMapper().readTree(backupService.exportDatabase());
        legacy.put("version", 1);
        legacy.remove("manifest");
        tools.jackson.databind.node.ArrayNode tables =
                (tools.jackson.databind.node.ArrayNode) legacy.path("tables");
        int omittedIndex = -1;
        for (int index = 0; index < tables.size(); index++) {
            if ("second_records".equals(tables.get(index).path("name").asText())) {
                omittedIndex = index;
                break;
            }
        }
        assertTrue(omittedIndex >= 0);
        tables.remove(omittedIndex);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> backupService.importDatabase(new ObjectMapper().writeValueAsBytes(legacy)));

        assertTrue(exception.getMessage().contains("table inventory"));
        assertEquals(1, sourceJdbc.queryForObject(
                "SELECT COUNT(*) FROM migration_records WHERE id = 1", Integer.class));
        assertEquals(1, sourceJdbc.queryForObject(
                "SELECT COUNT(*) FROM second_records WHERE id = 2", Integer.class));
    }

    @Test
    void rollsBackCrossDatabaseRestoreWhenForeignKeyValidationFindsAnOrphan() throws Exception {
        targetJdbc.execute("CREATE TABLE parent_records (id INTEGER PRIMARY KEY)");
        targetJdbc.execute("""
                CREATE TABLE child_records (
                    id INTEGER PRIMARY KEY,
                    parent_id INTEGER NOT NULL,
                    CONSTRAINT fk_child_parent FOREIGN KEY (parent_id) REFERENCES parent_records (id)
                )
                """);
        targetJdbc.update("INSERT INTO parent_records (id) VALUES (1)");
        targetJdbc.update("INSERT INTO child_records (id, parent_id) VALUES (1, 1)");
        byte[] backup = """
                {
                  "format": "cogitosum-accounting-backup",
                  "version": 1,
                  "tables": [
                    {"name":"parent_records","rows":[{"id":2}]},
                    {"name":"child_records","rows":[{"id":2,"parent_id":99}]}
                  ]
                }
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8);

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service.importDatabaseInto(backup, targetDataSource));

        assertTrue(exception.getMessage().contains("orphan references"));
        assertEquals(1, targetJdbc.queryForObject("SELECT COUNT(*) FROM parent_records WHERE id = 1", Integer.class));
        assertEquals(1, targetJdbc.queryForObject(
                "SELECT COUNT(*) FROM child_records WHERE id = 1 AND parent_id = 1", Integer.class));
        assertEquals(0, targetJdbc.queryForObject("SELECT COUNT(*) FROM parent_records WHERE id = 2", Integer.class));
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
    void migratesSalesQuoteDatesBetweenSqliteAndMysqlCompatibleSchemasInBothDirections() throws Exception {
        DriverManagerDataSource sqliteSource = sqliteDataSource("sales-quotes-source.sqlite");
        DriverManagerDataSource mysqlCompatibleTarget = mysqlCompatibleDataSource("sales_quotes_mysql_target");
        createSalesQuoteDateSchema(sqliteSource);
        createSalesQuoteDateSchema(mysqlCompatibleTarget);
        new JdbcTemplate(sqliteSource).update(
                "INSERT INTO sales_quotes (id, quote_date, valid_until) VALUES (?, ?, ?)",
                1L, java.sql.Date.valueOf("2026-09-30"), java.sql.Date.valueOf("2026-10-30"));

        DatabaseBackupService sqliteExporter = new DatabaseBackupService(
                new JdbcTemplate(sqliteSource), sqliteSource, new ObjectMapper(), mock(EntityManager.class));
        var sqliteToMysql = sqliteExporter.exportDatabaseForMigration(mysqlCompatibleTarget);
        assertTrue(sqliteToMysql.exportedTables().stream().anyMatch(name -> name.equalsIgnoreCase("sales_quotes")));
        assertEquals(1, sqliteExporter.importDatabaseInto(sqliteToMysql.content(), mysqlCompatibleTarget));
        assertSalesQuoteDates(mysqlCompatibleTarget);

        DriverManagerDataSource sqliteReturnTarget = sqliteDataSource("sales-quotes-return.sqlite");
        createSalesQuoteDateSchema(sqliteReturnTarget);
        DatabaseBackupService mysqlExporter = new DatabaseBackupService(
                new JdbcTemplate(mysqlCompatibleTarget), mysqlCompatibleTarget,
                new ObjectMapper(), mock(EntityManager.class));
        var mysqlToSqlite = mysqlExporter.exportDatabaseForMigration(sqliteReturnTarget);
        assertEquals(1, mysqlExporter.importDatabaseInto(mysqlToSqlite.content(), sqliteReturnTarget));
        assertSalesQuoteDates(sqliteReturnTarget);
    }

    @Test
    void migratesDocumentEvidenceAndChecksumsBetweenSqliteAndMysqlCompatibleSchemasInBothDirections()
            throws Exception {
        DriverManagerDataSource sqliteSource = sqliteDataSource("document-evidence-source.sqlite");
        DriverManagerDataSource mysqlCompatibleTarget = mysqlCompatibleDataSource("document_evidence_target");
        createDocumentEvidenceSchema(sqliteSource);
        createDocumentEvidenceSchema(mysqlCompatibleTarget);
        insertDocumentEvidenceSample(sqliteSource);

        DatabaseBackupService sqliteExporter = new DatabaseBackupService(
                new JdbcTemplate(sqliteSource), sqliteSource, new ObjectMapper(), mock(EntityManager.class));
        var sqliteToMysql = sqliteExporter.exportDatabaseForMigration(mysqlCompatibleTarget);
        assertTrue(sqliteToMysql.exportedTables().stream()
                .anyMatch(name -> name.equalsIgnoreCase("document_audit_events")));
        assertEquals(5, sqliteExporter.importDatabaseInto(sqliteToMysql.content(), mysqlCompatibleTarget));
        assertDocumentEvidence(mysqlCompatibleTarget);

        DriverManagerDataSource sqliteReturnTarget = sqliteDataSource("document-evidence-return.sqlite");
        createDocumentEvidenceSchema(sqliteReturnTarget);
        DatabaseBackupService mysqlExporter = new DatabaseBackupService(
                new JdbcTemplate(mysqlCompatibleTarget), mysqlCompatibleTarget,
                new ObjectMapper(), mock(EntityManager.class));
        var mysqlToSqlite = mysqlExporter.exportDatabaseForMigration(sqliteReturnTarget);
        assertEquals(5, mysqlExporter.importDatabaseInto(mysqlToSqlite.content(), sqliteReturnTarget));
        assertDocumentEvidence(sqliteReturnTarget);
    }

    @Test
    void refusesToExportDocumentBytesWhenTheirStoredChecksumDoesNotMatch() throws Exception {
        DriverManagerDataSource source = sqliteDataSource("corrupt-document-source.sqlite");
        createDocumentEvidenceSchema(source);
        insertDocumentEvidenceSample(source);
        JdbcTemplate jdbc = new JdbcTemplate(source);
        jdbc.update("UPDATE document_attachment_contents SET content = ? WHERE attachment_id = 11",
                "tampered content".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        DatabaseBackupService exporter = new DatabaseBackupService(
                jdbc, source, new ObjectMapper(), mock(EntityManager.class));

        assertThrows(IllegalStateException.class, exporter::exportDatabase);
    }

    @Test
    void recordsDatabaseRestoreInTheRestoredCompanyAuditTrail() throws Exception {
        DriverManagerDataSource source = mysqlCompatibleDataSource("document_restore_audit");
        createDocumentEvidenceSchema(source);
        insertDocumentEvidenceSample(source);
        DatabaseBackupService backupService = new DatabaseBackupService(
                new JdbcTemplate(source), source, new ObjectMapper(), mock(EntityManager.class));
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        ObjectNode legacyBackup = (ObjectNode) new ObjectMapper().readTree(backupService.exportDatabase());
        legacyBackup.put("version", 1);
        legacyBackup.remove("manifest");
        for (var table : legacyBackup.path("tables")) {
            if ("document_attachments".equals(table.path("name").asText())) {
                for (var row : table.path("rows")) {
                    ((ObjectNode) row).remove("content_sha256");
                }
            } else if ("invoice_final_pdfs".equals(table.path("name").asText())) {
                for (var row : table.path("rows")) {
                    ((ObjectNode) row).remove("pdf_sha256");
                }
            }
        }
        byte[] backup = new ObjectMapper().writeValueAsBytes(legacyBackup);

        backupService.importDatabase(backup);

        JdbcTemplate jdbc = new JdbcTemplate(source);
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM document_audit_events
                WHERE event_type = 'DATABASE_RESTORED' AND actor = 'system' AND company_id = 1
                """, Integer.class));
        assertTrue(jdbc.queryForObject("""
                SELECT content_sha256 FROM document_attachments WHERE id = 11
                """, String.class) != null);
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

    private void createSalesQuoteDateSchema(DataSource dataSource) {
        new JdbcTemplate(dataSource).execute("""
                CREATE TABLE sales_quotes (
                    id BIGINT NOT NULL PRIMARY KEY,
                    quote_date DATE NOT NULL,
                    valid_until DATE NOT NULL
                )
                """);
    }

    private void createDocumentEvidenceSchema(DataSource dataSource) throws Exception {
        boolean sqlite;
        try (var connection = dataSource.getConnection()) {
            sqlite = connection.getMetaData().getDatabaseProductName().toLowerCase(java.util.Locale.ROOT)
                    .contains("sqlite");
        }
        String identity = sqlite ? "INTEGER PRIMARY KEY" : "BIGINT AUTO_INCREMENT PRIMARY KEY";
        String dateTimeType = sqlite ? "DATETIME" : "DATETIME(6)";
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE TABLE companies (id BIGINT NOT NULL PRIMARY KEY)");
        jdbc.execute("CREATE TABLE document_attachments ("
                + "id " + identity + ", company_id BIGINT NOT NULL, invoice_id BIGINT, bill_id BIGINT, "
                + "filename VARCHAR(255) NOT NULL, content_type VARCHAR(100) NOT NULL, "
                + "content_length BIGINT NOT NULL, content_sha256 CHAR(64), created_at "
                + dateTimeType + " NOT NULL)");
        jdbc.execute("CREATE TABLE document_attachment_contents ("
                + "attachment_id BIGINT NOT NULL PRIMARY KEY, content BLOB NOT NULL)");
        jdbc.execute("CREATE TABLE invoice_final_pdfs ("
                + "invoice_id BIGINT NOT NULL PRIMARY KEY, pdf_data BLOB NOT NULL, pdf_sha256 CHAR(64), "
                + "created_by VARCHAR(255), created_at " + dateTimeType + " NOT NULL)");
        jdbc.execute("CREATE TABLE document_audit_events ("
                + "id " + identity + ", company_id BIGINT NOT NULL, event_type VARCHAR(40) NOT NULL, "
                + "target_type VARCHAR(32) NOT NULL, target_id BIGINT, invoice_id BIGINT, bill_id BIGINT, "
                + "filename VARCHAR(255), content_type VARCHAR(100), content_length BIGINT, "
                + "content_sha256 CHAR(64), occurred_at " + dateTimeType + " NOT NULL, actor VARCHAR(255) NOT NULL)");
    }

    private void insertDocumentEvidenceSample(DataSource dataSource) {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        byte[] attachment = "supporting document".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] finalPdf = "final invoice".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Timestamp createdAt = Timestamp.valueOf("2026-10-19 10:15:00");
        jdbc.update("INSERT INTO companies (id) VALUES (1)");
        jdbc.update("""
                INSERT INTO document_attachments
                    (id, company_id, invoice_id, filename, content_type, content_length, content_sha256, created_at)
                VALUES (11, 1, 21, 'support.pdf', 'application/pdf', ?, ?, ?)
                """, attachment.length, DocumentAuditService.sha256(attachment), createdAt);
        jdbc.update("INSERT INTO document_attachment_contents (attachment_id, content) VALUES (11, ?)",
                attachment);
        jdbc.update("""
                INSERT INTO invoice_final_pdfs
                    (invoice_id, pdf_data, pdf_sha256, created_by, created_at)
                VALUES (21, ?, ?, 'accountant@example.test', ?)
                """, finalPdf, DocumentAuditService.sha256(finalPdf), createdAt);
        jdbc.update("""
                INSERT INTO document_audit_events
                    (id, company_id, event_type, target_type, target_id, invoice_id, filename,
                     content_type, content_length, content_sha256, occurred_at, actor)
                VALUES (31, 1, 'ATTACHMENT_UPLOADED', 'ATTACHMENT', 11, 21, 'support.pdf',
                        'application/pdf', ?, ?, ?, 'accountant@example.test')
                """, attachment.length, DocumentAuditService.sha256(attachment), createdAt);
    }

    private void assertDocumentEvidence(DataSource dataSource) {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        byte[] attachment = jdbc.queryForObject(
                "SELECT content FROM document_attachment_contents WHERE attachment_id = 11", byte[].class);
        byte[] finalPdf = jdbc.queryForObject(
                "SELECT pdf_data FROM invoice_final_pdfs WHERE invoice_id = 21", byte[].class);
        assertArrayEquals("supporting document".getBytes(java.nio.charset.StandardCharsets.UTF_8), attachment);
        assertArrayEquals("final invoice".getBytes(java.nio.charset.StandardCharsets.UTF_8), finalPdf);
        assertEquals(DocumentAuditService.sha256(attachment), jdbc.queryForObject(
                "SELECT content_sha256 FROM document_attachments WHERE id = 11", String.class));
        assertEquals(DocumentAuditService.sha256(finalPdf), jdbc.queryForObject(
                "SELECT pdf_sha256 FROM invoice_final_pdfs WHERE invoice_id = 21", String.class));
        assertEquals("accountant@example.test", jdbc.queryForObject(
                "SELECT actor FROM document_audit_events WHERE id = 31", String.class));
    }

    private void assertSalesQuoteDates(DataSource dataSource) {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        assertEquals(java.sql.Date.valueOf("2026-09-30"),
                jdbc.queryForObject("SELECT quote_date FROM sales_quotes WHERE id = 1", java.sql.Date.class));
        assertEquals(java.sql.Date.valueOf("2026-10-30"),
                jdbc.queryForObject("SELECT valid_until FROM sales_quotes WHERE id = 1", java.sql.Date.class));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM sales_quotes WHERE quote_date BETWEEN ? AND ?",
                Integer.class, java.sql.Date.valueOf("2026-09-30"), java.sql.Date.valueOf("2026-10-01")));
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
