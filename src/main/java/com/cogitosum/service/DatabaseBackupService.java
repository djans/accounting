package com.cogitosum.service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.util.unit.DataSize;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.io.IOException;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.Types;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.Base64;
import java.util.HexFormat;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

@Service
public class DatabaseBackupService {

    private static final String FORMAT = "cogitosum-accounting-backup";
    private static final int BACKUP_VERSION = 2;
    private static final String TRANSIENT_PREVIEW_TABLE = "migration_import_previews";
    private final JdbcTemplate jdbcTemplate;
    private final DataSource dataSource;
    private final ObjectMapper objectMapper;
    private final EntityManager entityManager;
    private long maxUploadBytes = DataSize.ofMegabytes(20).toBytes();

    public DatabaseBackupService(JdbcTemplate jdbcTemplate, DataSource dataSource,
                                 ObjectMapper objectMapper, EntityManager entityManager) {
        this.jdbcTemplate = jdbcTemplate;
        this.dataSource = dataSource;
        this.objectMapper = objectMapper;
        this.entityManager = entityManager;
    }

    @Value("${app.database.max-upload-size:20MB}")
    public void setMaxUploadSize(DataSize maxUploadSize) {
        this.maxUploadBytes = maxUploadSize.toBytes();
    }

    @Transactional(readOnly = true)
    public byte[] exportDatabase() throws IOException {
        verifyDocumentIntegrity(jdbcTemplate, dataSource);
        Map<String, String> sourceToExportedNames = new LinkedHashMap<>();
        for (String table : getExportableTableNames(dataSource)) {
            sourceToExportedNames.put(table, table);
        }
        return exportTables(sourceToExportedNames);
    }

    public Set<String> getSourceTableNames() {
        return new LinkedHashSet<>(getTableNames(dataSource));
    }

    @Transactional(readOnly = true)
    public MigrationExport exportDatabaseForMigration(DataSource targetDataSource) throws IOException {
        verifyDocumentIntegrity(jdbcTemplate, dataSource);
        Map<String, String> targetNamesByNormalizedName = new java.util.HashMap<>();
        for (String table : getTableNames(targetDataSource)) {
            targetNamesByNormalizedName.putIfAbsent(table.toLowerCase(Locale.ROOT), table);
        }

        Map<String, String> sourceToTargetNames = new LinkedHashMap<>();
        Map<String, Map<String, String>> sourceToTargetColumns = new java.util.HashMap<>();
        List<String> skippedTables = new ArrayList<>();
        List<String> skippedColumns = new ArrayList<>();
        for (String sourceTable : getExportableTableNames(dataSource)) {
            String targetTable = targetNamesByNormalizedName.get(sourceTable.toLowerCase(Locale.ROOT));
            if (targetTable == null) {
                skippedTables.add(sourceTable);
                continue;
            }

            Map<String, String> targetColumnsByNormalizedName = new java.util.HashMap<>();
            for (String column : getColumnTypes(targetDataSource, targetTable).keySet()) {
                targetColumnsByNormalizedName.putIfAbsent(column.toLowerCase(Locale.ROOT), column);
            }
            Map<String, String> sourceColumnsToTargetNames = new LinkedHashMap<>();
            List<String> sourceColumns = getColumnTypes(dataSource, sourceTable).keySet().stream()
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .toList();
            for (String sourceColumn : sourceColumns) {
                String targetColumn = targetColumnsByNormalizedName.get(sourceColumn.toLowerCase(Locale.ROOT));
                if (targetColumn == null) {
                    skippedColumns.add(targetTable + "." + sourceColumn);
                } else {
                    sourceColumnsToTargetNames.put(sourceColumn.toLowerCase(Locale.ROOT), targetColumn);
                }
            }
            if (sourceColumnsToTargetNames.isEmpty()) {
                skippedTables.add(sourceTable);
                continue;
            }
            sourceToTargetNames.put(sourceTable, targetTable);
            sourceToTargetColumns.put(sourceTable, sourceColumnsToTargetNames);
        }
        return new MigrationExport(
                exportTables(sourceToTargetNames, sourceToTargetColumns),
                new ArrayList<>(sourceToTargetNames.values()),
                skippedTables,
                skippedColumns);
    }

    private byte[] exportTables(Map<String, String> sourceToExportedNames) throws IOException {
        return exportTables(sourceToExportedNames, Map.of());
    }

    private byte[] exportTables(Map<String, String> sourceToExportedNames,
                                Map<String, Map<String, String>> sourceToTargetColumns) throws IOException {
        ObjectNode backup = objectMapper.createObjectNode();
        backup.put("format", FORMAT);
        backup.put("version", BACKUP_VERSION);
        backup.put("createdAt", java.time.Instant.now().toString());

        ArrayNode tables = backup.putArray("tables");
        ArrayNode inventory = objectMapper.createArrayNode();
        for (Map.Entry<String, String> entry : sourceToExportedNames.entrySet()) {
            String sourceTable = entry.getKey();
            ObjectNode tableNode = tables.addObject();
            tableNode.put("name", entry.getValue());
            ArrayNode rows = tableNode.putArray("rows");
            Map<String, String> columnNames = sourceToTargetColumns.get(sourceTable);
            jdbcTemplate.queryForList("SELECT * FROM " + quote(dataSource, sourceTable)).forEach(row -> {
                ObjectNode rowNode = rows.addObject();
                row.forEach((column, value) -> {
                    String exportedColumn = columnNames == null
                            ? column
                            : columnNames.get(column.toLowerCase(Locale.ROOT));
                    if (exportedColumn != null) {
                        rowNode.set(exportedColumn, objectMapper.valueToTree(value));
                    }
                });
            });
            String tableHash = sha256(rows);
            tableNode.put("rowCount", rows.size());
            tableNode.put("sha256", tableHash);
            ObjectNode summary = inventory.addObject();
            summary.put("name", entry.getValue());
            summary.put("rowCount", rows.size());
            summary.put("sha256", tableHash);
        }
        ObjectNode manifest = backup.putObject("manifest");
        manifest.put("tableCount", inventory.size());
        manifest.set("tables", inventory);
        manifest.put("inventorySha256", sha256(inventory));
        return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(backup);
    }

    @Transactional
    public int importDatabase(byte[] content) throws IOException {
        requireUploadSize(content);
        JsonNode backup = objectMapper.readTree(content);
        int importedRows = importDatabase(backup, jdbcTemplate, dataSource, true);
        backfillMissingDocumentHashes(jdbcTemplate, dataSource);
        verifyDocumentIntegrity(jdbcTemplate, dataSource);
        verifyReferentialIntegrity(jdbcTemplate, dataSource);
        recordDatabaseRestoreEvents(jdbcTemplate, dataSource);
        entityManager.clear();
        return importedRows;
    }

    public int importDatabaseInto(byte[] content, DataSource targetDataSource) throws IOException {
        JsonNode backup = objectMapper.readTree(content);
        JdbcTemplate targetJdbcTemplate = new JdbcTemplate(targetDataSource);
        Integer importedRows = new TransactionTemplate(new DataSourceTransactionManager(targetDataSource))
                .execute(status -> {
                    int rows = importDatabase(backup, targetJdbcTemplate, targetDataSource, false);
                    backfillMissingDocumentHashes(targetJdbcTemplate, targetDataSource);
                    verifyDocumentIntegrity(targetJdbcTemplate, targetDataSource);
                    verifyReferentialIntegrity(targetJdbcTemplate, targetDataSource);
                    return rows;
                });
        if (importedRows == null) {
            throw new IllegalStateException("Database restore completed without a row count");
        }
        return importedRows;
    }

    private void requireUploadSize(byte[] content) {
        if (content == null || content.length == 0) {
            throw new IllegalArgumentException("Select a non-empty backup file.");
        }
        if (content.length > maxUploadBytes) {
            throw new IllegalArgumentException("The backup exceeds the configured upload size limit.");
        }
    }

    private void verifyDocumentIntegrity(JdbcTemplate template, DataSource source) {
        Set<String> tables = getTableNames(source).stream()
                .map(name -> name.toLowerCase(Locale.ROOT))
                .collect(java.util.stream.Collectors.toSet());
        if (tables.contains("document_attachments") && tables.contains("document_attachment_contents")
                && hasColumn(source, "document_attachments", "content_sha256")) {
            template.query("""
                    SELECT attachment.id, attachment.content_sha256, content.content
                    FROM document_attachments attachment
                    LEFT JOIN document_attachment_contents content
                      ON content.attachment_id = attachment.id
                    """, result -> {
                byte[] content = result.getBytes("content");
                String expected = result.getString("content_sha256");
                if (content == null || expected == null
                        || !expected.equals(DocumentAuditService.sha256(content))) {
                    throw new IllegalStateException(
                            "Attachment integrity validation failed for document " + result.getLong("id"));
                }
            });
        }
        if (tables.contains("invoice_final_pdfs")
                && hasColumn(source, "invoice_final_pdfs", "pdf_sha256")) {
            template.query("""
                    SELECT invoice_id, pdf_sha256, pdf_data FROM invoice_final_pdfs
                    """, result -> {
                byte[] content = result.getBytes("pdf_data");
                String expected = result.getString("pdf_sha256");
                if (content == null || expected == null
                        || !expected.equals(DocumentAuditService.sha256(content))) {
                    throw new IllegalStateException(
                            "Final invoice PDF integrity validation failed for invoice " + result.getLong("invoice_id"));
                }
            });
        }
    }

    private boolean hasColumn(DataSource source, String table, String column) {
        return getColumnTypes(source, table).keySet().stream().anyMatch(name -> name.equalsIgnoreCase(column));
    }

    private void backfillMissingDocumentHashes(JdbcTemplate template, DataSource source) {
        Set<String> tables = getTableNames(source).stream()
                .map(name -> name.toLowerCase(Locale.ROOT))
                .collect(java.util.stream.Collectors.toSet());
        if (tables.contains("document_attachments") && tables.contains("document_attachment_contents")
                && hasColumn(source, "document_attachments", "content_sha256")) {
            List<DocumentChecksum> checksums = new ArrayList<>();
            template.query("""
                    SELECT attachment.id, content.content
                    FROM document_attachments attachment
                    JOIN document_attachment_contents content
                      ON content.attachment_id = attachment.id
                    WHERE attachment.content_sha256 IS NULL
                    """, (org.springframework.jdbc.core.RowCallbackHandler) result -> checksums.add(new DocumentChecksum(
                    result.getLong("id"), DocumentAuditService.sha256(result.getBytes("content")))));
            for (DocumentChecksum checksum : checksums) {
                template.update("UPDATE document_attachments SET content_sha256 = ? WHERE id = ?",
                        checksum.sha256(), checksum.id());
            }
        }
        if (tables.contains("invoice_final_pdfs")
                && hasColumn(source, "invoice_final_pdfs", "pdf_sha256")) {
            List<DocumentChecksum> checksums = new ArrayList<>();
            template.query("""
                    SELECT invoice_id, pdf_data
                    FROM invoice_final_pdfs
                    WHERE pdf_sha256 IS NULL
                    """, (org.springframework.jdbc.core.RowCallbackHandler) result -> checksums.add(new DocumentChecksum(
                    result.getLong("invoice_id"), DocumentAuditService.sha256(result.getBytes("pdf_data")))));
            for (DocumentChecksum checksum : checksums) {
                template.update("UPDATE invoice_final_pdfs SET pdf_sha256 = ? WHERE invoice_id = ?",
                        checksum.sha256(), checksum.id());
            }
        }
    }

    private void recordDatabaseRestoreEvents(JdbcTemplate template, DataSource source) {
        Set<String> tables = getTableNames(source).stream()
                .map(name -> name.toLowerCase(Locale.ROOT))
                .collect(java.util.stream.Collectors.toSet());
        if (!tables.contains("document_audit_events") || !tables.contains("companies")) {
            return;
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String actor = authentication != null && authentication.isAuthenticated()
                && !"anonymousUser".equals(authentication.getName())
                ? authentication.getName() : "system";
        List<Long> companyIds = template.query("SELECT id FROM companies",
                (result, rowNumber) -> result.getLong("id"));
        for (Long companyId : companyIds) {
            template.update("""
                INSERT INTO document_audit_events (
                    company_id, event_type, target_type, occurred_at, actor
                ) VALUES (?, 'DATABASE_RESTORED', 'DATABASE', CURRENT_TIMESTAMP, ?)
                """, companyId, actor);
        }
    }

    private record DocumentChecksum(long id, String sha256) {
    }

    private int importDatabase(
            JsonNode backup, JdbcTemplate targetJdbcTemplate, DataSource targetDataSource, boolean requireComplete) {
        int backupVersion = backup.path("version").asInt();
        if (!FORMAT.equals(backup.path("format").asText())
                || (backupVersion != 1 && backupVersion != BACKUP_VERSION)
                || !backup.path("tables").isArray()) {
            throw new IllegalArgumentException("Invalid or unsupported backup file");
        }

        List<JsonNode> backupTables = new ArrayList<>();
        backup.path("tables").forEach(backupTables::add);
        Set<String> availableTables = new HashSet<>(getTableNames(targetDataSource));
        Set<String> exportableTables = availableTables.stream()
                .filter(name -> !TRANSIENT_PREVIEW_TABLE.equalsIgnoreCase(name))
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        Set<String> requestedTables = new LinkedHashSet<>();
        Map<String, Map<String, SqlColumnType>> tableColumnTypes = new java.util.HashMap<>();
        validateBackupManifest(backup, backupTables, backupVersion);
        for (JsonNode table : backupTables) {
            String name = table.path("name").asText();
            if (TRANSIENT_PREVIEW_TABLE.equalsIgnoreCase(name)) {
                throw new IllegalArgumentException("Backups cannot contain transient migration previews.");
            }
            if (name.isBlank() || !availableTables.contains(name) || !requestedTables.add(name)) {
                throw new IllegalArgumentException("Backup contains an unknown or duplicate table: " + name);
            }
            if (!table.path("rows").isArray()) {
                throw new IllegalArgumentException("Backup table does not contain a row array: " + name);
            }
            Map<String, SqlColumnType> columnTypes = getColumnTypes(targetDataSource, name);
            Set<String> availableColumns = columnTypes.keySet().stream()
                    .map(column -> column.toLowerCase(Locale.ROOT))
                    .collect(java.util.stream.Collectors.toSet());
            for (JsonNode row : table.path("rows")) {
                if (!row.isObject()) {
                    throw new IllegalArgumentException("Backup contains an invalid row in table: " + name);
                }
                row.properties().forEach(field -> {
                    String column = field.getKey();
                    if (!availableColumns.contains(column.toLowerCase(Locale.ROOT))) {
                        throw new IllegalArgumentException(
                                "Backup contains an unknown column " + column + " in table " + name);
                    }
                });
            }
            tableColumnTypes.put(name, columnTypes);
        }
        if (requireComplete && !requestedTables.equals(exportableTables)) {
            Set<String> missingTables = new LinkedHashSet<>(exportableTables);
            missingTables.removeAll(requestedTables);
            Set<String> extraTables = new LinkedHashSet<>(requestedTables);
            extraTables.removeAll(exportableTables);
            throw new IllegalArgumentException(
                    "Backup table inventory does not match the current database; missing="
                            + missingTables + ", unsupported=" + extraTables);
        }

        setReferentialIntegrity(targetJdbcTemplate, targetDataSource, false);
        try {
            for (String table : availableTables) {
                targetJdbcTemplate.update("DELETE FROM " + quote(targetDataSource, table));
            }
            int importedRows = 0;
            for (JsonNode table : backupTables) {
                String tableName = table.path("name").asText();
                Map<String, SqlColumnType> columnTypes = tableColumnTypes.get(tableName);
                Iterator<JsonNode> rows = table.path("rows").values().iterator();
                while (rows.hasNext()) {
                    JsonNode row = rows.next();
                    List<String> columns = new ArrayList<>();
                    List<Object> values = new ArrayList<>();
                    row.properties().forEach(field -> {
                        columns.add(field.getKey());
                        values.add(toJdbcValue(field.getValue(), findColumnType(columnTypes, field.getKey())));
                    });
                    if (!columns.isEmpty()) {
                        String columnList = columns.stream().map(column -> quote(targetDataSource, column))
                                .reduce((a, b) -> a + ", " + b).orElseThrow();
                        String placeholders = columns.stream().map(column -> "?").reduce((a, b) -> a + ", " + b).orElseThrow();
                        targetJdbcTemplate.update("INSERT INTO " + quote(targetDataSource, tableName)
                                + " (" + columnList + ") VALUES (" + placeholders + ")", values.toArray());
                        importedRows++;
                    }
                }
            }
            return importedRows;
        } finally {
            setReferentialIntegrity(targetJdbcTemplate, targetDataSource, true);
        }
    }

    private void validateBackupManifest(JsonNode backup, List<JsonNode> tables, int version) {
        if (version == 1) {
            return;
        }
        JsonNode manifest = backup.path("manifest");
        JsonNode inventory = manifest.path("tables");
        if (!manifest.isObject() || !inventory.isArray()
                || manifest.path("tableCount").asInt(-1) != tables.size()
                || inventory.size() != tables.size()
                || !manifest.path("inventorySha256").asText().equals(sha256(inventory))) {
            throw new IllegalArgumentException("Backup integrity manifest is missing or invalid.");
        }

        Map<String, JsonNode> expectedByName = new java.util.HashMap<>();
        for (JsonNode expected : inventory) {
            String name = expected.path("name").asText();
            if (name.isBlank() || expectedByName.putIfAbsent(name, expected) != null) {
                throw new IllegalArgumentException("Backup integrity manifest contains an invalid table inventory.");
            }
        }
        Set<String> seen = new HashSet<>();
        for (JsonNode table : tables) {
            String name = table.path("name").asText();
            JsonNode rows = table.path("rows");
            JsonNode expected = expectedByName.get(name);
            if (!seen.add(name) || expected == null || !rows.isArray()) {
                throw new IllegalArgumentException("Backup integrity manifest does not match the table data.");
            }
            int rowCount = rows.size();
            String tableHash = sha256(rows);
            if (table.path("rowCount").asInt(-1) != rowCount
                    || !table.path("sha256").asText().equals(tableHash)
                    || expected.path("rowCount").asInt(-1) != rowCount
                    || !expected.path("sha256").asText().equals(tableHash)) {
                throw new IllegalArgumentException("Backup integrity check failed for table " + name);
            }
        }
        if (seen.size() != expectedByName.size()) {
            throw new IllegalArgumentException("Backup integrity manifest does not include every table.");
        }
    }

    private String sha256(JsonNode node) {
        try {
            JsonNode canonicalNode = objectMapper.readTree(objectMapper.writeValueAsBytes(node));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(objectMapper.writeValueAsBytes(canonicalNode)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available.", exception);
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Could not calculate a backup integrity hash.", exception);
        }
    }

    private Set<String> getExportableTableNames(DataSource sourceDataSource) {
        return getTableNames(sourceDataSource).stream()
                .filter(name -> !TRANSIENT_PREVIEW_TABLE.equalsIgnoreCase(name))
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
    }

    private Set<String> getTableNames() {
        return getTableNames(dataSource);
    }

    private Set<String> getTableNames(DataSource sourceDataSource) {
        Set<String> tables = new LinkedHashSet<>();
        try (Connection connection = sourceDataSource.getConnection()) {
            DatabaseMetaData metadata = connection.getMetaData();
            boolean sqlite = metadata.getDatabaseProductName().toLowerCase(Locale.ROOT).contains("sqlite");
            String catalog = sqlite ? null : connection.getCatalog();
            String schema = sqlite ? null : connection.getSchema();
            try (ResultSet result = metadata.getTables(catalog, schema, "%", new String[]{"TABLE"})) {
                while (result.next()) {
                    String name = result.getString("TABLE_NAME");
                    if (name != null && !name.startsWith("flyway")
                            && (!sqlite || !name.startsWith("sqlite_"))) {
                        tables.add(name);
                    }
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("Could not inspect database tables", e);
        }
        return tables;
    }

    private Map<String, SqlColumnType> getColumnTypes(DataSource sourceDataSource, String tableName) {
        Map<String, SqlColumnType> columnTypes = new java.util.HashMap<>();
        try (Connection connection = sourceDataSource.getConnection()) {
            DatabaseMetaData metadata = connection.getMetaData();
            boolean sqlite = metadata.getDatabaseProductName().toLowerCase(Locale.ROOT).contains("sqlite");
            String catalog = sqlite ? null : connection.getCatalog();
            String schema = sqlite ? null : connection.getSchema();
            try (ResultSet result = metadata.getColumns(catalog, schema, tableName, "%")) {
                while (result.next()) {
                    columnTypes.put(result.getString("COLUMN_NAME"),
                            new SqlColumnType(result.getInt("DATA_TYPE"), result.getString("TYPE_NAME")));
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("Could not inspect columns for table " + tableName, e);
        }
        return columnTypes;
    }

    private Object toJdbcValue(JsonNode value, SqlColumnType columnType) {
        if (value == null || value.isNull()) return null;
        if (columnType != null && isTimestampType(columnType)) {
            return toTimestamp(value);
        }
        if (columnType != null && isDateType(columnType)) {
            try {
                LocalDate date;
                if (value.isNumber()) {
                    date = Instant.ofEpochMilli(value.longValue())
                            .atZone(ZoneId.systemDefault())
                            .toLocalDate();
                } else {
                    String text = value.asText().trim();
                    date = LocalDate.parse(text.substring(0, 10));
                }
                return Date.valueOf(date);
            } catch (RuntimeException exception) {
                throw new IllegalArgumentException(
                        "Invalid date value for SQL column type " + columnType.typeName(), exception);
            }
        }
        if (value.isBoolean()) return value.booleanValue();
        if (value.isIntegralNumber()) return value.longValue();
        if (value.isFloatingPointNumber()) return value.decimalValue();
        String text = value.asText();
        if (columnType == null) return text;
        int sqlType = columnType.jdbcType();
        try {
            if (sqlType == Types.BOOLEAN || sqlType == Types.BIT
                    || "BOOLEAN".equalsIgnoreCase(columnType.typeName())) {
                if ("true".equalsIgnoreCase(text) || "1".equals(text)) return true;
                if ("false".equalsIgnoreCase(text) || "0".equals(text)) return false;
                byte[] bits = Base64.getDecoder().decode(text);
                if (bits.length == 0) {
                    throw new IllegalArgumentException("Boolean value is empty");
                }
                for (byte bit : bits) {
                    if (bit != 0) return true;
                }
                return false;
            }
            if (sqlType == Types.TIME || sqlType == Types.TIME_WITH_TIMEZONE) {
                return java.sql.Time.valueOf(text.substring(0, 8));
            }
            if (sqlType == Types.BINARY || sqlType == Types.VARBINARY
                    || sqlType == Types.LONGVARBINARY || sqlType == Types.BLOB
                    || "BLOB".equalsIgnoreCase(columnType.typeName())) {
                return Base64.getDecoder().decode(text);
            }
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Invalid value for SQL type " + sqlType + ": " + text, e);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid binary value for SQL type " + sqlType, e);
        }
        return text;
    }

    private boolean isDateType(SqlColumnType columnType) {
        return columnType.jdbcType() == Types.DATE
                || "DATE".equalsIgnoreCase(columnType.typeName());
    }

    private boolean isTimestampType(SqlColumnType columnType) {
        String typeName = columnType.typeName() == null
                ? ""
                : columnType.typeName().toUpperCase(Locale.ROOT);
        return columnType.jdbcType() == Types.TIMESTAMP
                || columnType.jdbcType() == Types.TIMESTAMP_WITH_TIMEZONE
                || typeName.contains("DATETIME")
                || typeName.contains("TIMESTAMP");
    }

    private Timestamp toTimestamp(JsonNode value) {
        if (value.isIntegralNumber() || value.isFloatingPointNumber()) {
            return Timestamp.from(Instant.ofEpochMilli(value.longValue()));
        }

        String text = value.asText().trim();
        try {
            return Timestamp.from(Instant.parse(text));
        } catch (java.time.format.DateTimeParseException ignored) {
            try {
                return Timestamp.from(OffsetDateTime.parse(text).toInstant());
            } catch (java.time.format.DateTimeParseException ignoredAgain) {
                try {
                    return Timestamp.valueOf(LocalDateTime.parse(text.replace(' ', 'T')));
                } catch (java.time.format.DateTimeParseException invalidTimestamp) {
                    throw new IllegalArgumentException("Invalid timestamp value: " + text, invalidTimestamp);
                }
            }
        }
    }

    private SqlColumnType findColumnType(Map<String, SqlColumnType> columnTypes, String columnName) {
        return columnTypes.entrySet().stream()
                .filter(entry -> entry.getKey().equalsIgnoreCase(columnName))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    private record SqlColumnType(int jdbcType, String typeName) {
    }

    private String quote(DataSource sourceDataSource, String identifier) {
        try (Connection connection = sourceDataSource.getConnection()) {
            String quote = connection.getMetaData().getIdentifierQuoteString().trim();
            return quote.isEmpty() ? identifier : quote + identifier.replace(quote, quote + quote) + quote;
        } catch (Exception e) {
            throw new IllegalStateException("Could not quote database identifier", e);
        }
    }

    private void setReferentialIntegrity(JdbcTemplate targetJdbcTemplate,
                                        DataSource targetDataSource,
                                        boolean enabled) {
        String product;
        try (Connection connection = targetDataSource.getConnection()) {
            product = connection.getMetaData().getDatabaseProductName().toLowerCase();
        } catch (Exception e) {
            throw new IllegalStateException("Could not identify database", e);
        }
        if (product.contains("mysql")) {
            targetJdbcTemplate.execute("SET FOREIGN_KEY_CHECKS = " + (enabled ? "1" : "0"));
        } else if (product.contains("h2")) {
            targetJdbcTemplate.execute("SET REFERENTIAL_INTEGRITY " + (enabled ? "TRUE" : "FALSE"));
        } else if (product.contains("sqlite")) {
            if (!enabled) {
                targetJdbcTemplate.execute("PRAGMA defer_foreign_keys = ON");
            }
        } else {
            throw new IllegalStateException("Database backup is not supported for " + product);
        }
    }

    private void verifyReferentialIntegrity(JdbcTemplate template, DataSource sourceDataSource) {
        for (String childTable : getTableNames(sourceDataSource)) {
            Map<String, List<ImportedKeyColumn>> constraints = importedKeys(sourceDataSource, childTable);
            for (Map.Entry<String, List<ImportedKeyColumn>> entry : constraints.entrySet()) {
                List<ImportedKeyColumn> columns = entry.getValue().stream()
                        .sorted(java.util.Comparator.comparingInt(ImportedKeyColumn::sequence))
                        .toList();
                if (columns.isEmpty()) {
                    continue;
                }
                String parentTable = columns.getFirst().parentTable();
                String join = columns.stream()
                        .map(column -> "child." + quote(sourceDataSource, column.foreignColumn())
                                + " = parent." + quote(sourceDataSource, column.parentColumn()))
                        .reduce((left, right) -> left + " AND " + right)
                        .orElseThrow();
                String allChildColumnsPresent = columns.stream()
                        .map(column -> "child." + quote(sourceDataSource, column.foreignColumn()) + " IS NOT NULL")
                        .reduce((left, right) -> left + " AND " + right)
                        .orElseThrow();
                String missingParentKey = columns.stream()
                        .map(column -> "parent." + quote(sourceDataSource, column.parentColumn()) + " IS NULL")
                        .reduce((left, right) -> left + " OR " + right)
                        .orElseThrow();
                String sql = "SELECT COUNT(*) FROM " + quote(sourceDataSource, childTable)
                        + " child LEFT JOIN " + quote(sourceDataSource, parentTable)
                        + " parent ON " + join + " WHERE " + allChildColumnsPresent
                        + " AND (" + missingParentKey + ")";
                Long orphanCount = template.queryForObject(sql, Long.class);
                if (orphanCount != null && orphanCount > 0) {
                    throw new IllegalStateException("Restore contains orphan references from table "
                            + childTable + " for constraint " + entry.getKey());
                }
            }
        }
    }

    private Map<String, List<ImportedKeyColumn>> importedKeys(
            DataSource sourceDataSource, String childTable) {
        Map<String, List<ImportedKeyColumn>> constraints = new LinkedHashMap<>();
        try (Connection connection = sourceDataSource.getConnection()) {
            DatabaseMetaData metadata = connection.getMetaData();
            boolean sqlite = metadata.getDatabaseProductName().toLowerCase(Locale.ROOT).contains("sqlite");
            String catalog = sqlite ? null : connection.getCatalog();
            try (ResultSet keys = metadata.getImportedKeys(catalog, null, childTable)) {
                while (keys.next()) {
                    String parentTable = keys.getString("PKTABLE_NAME");
                    String foreignColumn = keys.getString("FKCOLUMN_NAME");
                    String parentColumn = keys.getString("PKCOLUMN_NAME");
                    String foreignKeyName = keys.getString("FK_NAME");
                    String key = foreignKeyName == null || foreignKeyName.isBlank()
                            ? parentTable + "|" + foreignColumn
                            : foreignKeyName;
                    constraints.computeIfAbsent(key, unused -> new ArrayList<>()).add(
                            new ImportedKeyColumn(keys.getInt("KEY_SEQ"), foreignColumn, parentTable, parentColumn));
                }
            }
        } catch (Exception exception) {
            throw new IllegalStateException("Could not inspect foreign keys for table " + childTable, exception);
        }
        return constraints;
    }

    private record ImportedKeyColumn(int sequence, String foreignColumn, String parentTable, String parentColumn) {
    }

    public record MigrationExport(
            byte[] content,
            List<String> exportedTables,
            List<String> skippedTables,
            List<String> skippedColumns) {
        public MigrationExport {
            content = content.clone();
            exportedTables = List.copyOf(exportedTables);
            skippedTables = List.copyOf(skippedTables);
            skippedColumns = List.copyOf(skippedColumns);
        }

        @Override
        public byte[] content() {
            return content.clone();
        }
    }
}
