package com.cogitosum.migration.v1;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EncryptedMigrationPreviewStoreTest {

    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        DataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:preview-store-" + java.util.UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1",
                "sa", "");
        jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.execute("""
                CREATE TABLE migration_import_previews (
                    token_hash CHAR(64) NOT NULL PRIMARY KEY,
                    requested_by VARCHAR(255) NOT NULL,
                    company_id BIGINT NOT NULL,
                    expires_at_epoch BIGINT NOT NULL,
                    encrypted_package BLOB NOT NULL
                )
                """);
    }

    @Test
    void storesEncryptedPackageAndConsumesItOnceForItsOwnerAndCompany() {
        EncryptedMigrationPreviewStore store = new EncryptedMigrationPreviewStore(jdbcTemplate, KEY);
        byte[] packageBytes = "accounting package".getBytes(StandardCharsets.UTF_8);
        Instant now = Instant.parse("2026-12-14T22:00:00Z");
        store.save("token", "admin@example.test", 9L, now.plusSeconds(900), packageBytes);

        byte[] encrypted = jdbcTemplate.queryForObject(
                "SELECT encrypted_package FROM migration_import_previews", byte[].class);
        assertFalse(java.util.Arrays.equals(packageBytes, encrypted));
        assertThrows(IllegalArgumentException.class,
                () -> store.consume("token", "other@example.test", 9L, now));
        assertThrows(IllegalStateException.class,
                () -> store.consume("token", "admin@example.test", 10L, now));

        assertArrayEquals(packageBytes, store.consume("token", "admin@example.test", 9L, now));
        assertTrue(jdbcTemplate.queryForList("SELECT token_hash FROM migration_import_previews").isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> store.consume("token", "admin@example.test", 9L, now));
    }

    @Test
    void rejectsExpiredPreviewAndRequiresConfiguredEncryptionKey() {
        EncryptedMigrationPreviewStore store = new EncryptedMigrationPreviewStore(jdbcTemplate, KEY);
        Instant now = Instant.parse("2026-12-14T22:00:00Z");
        store.save("expired", "admin@example.test", 9L, now.minusSeconds(1),
                "package".getBytes(StandardCharsets.UTF_8));

        assertThrows(IllegalArgumentException.class,
                () -> store.consume("expired", "admin@example.test", 9L, now));
        assertFalse(new EncryptedMigrationPreviewStore(jdbcTemplate, "").isEncryptionConfigured());
        assertThrows(IllegalStateException.class, () -> new EncryptedMigrationPreviewStore(
                jdbcTemplate, "").save("no-key", "admin@example.test", 9L, now, new byte[]{1}));
    }

    @Test
    void allowsOnlyOneConcurrentConsumerAcrossStoreInstances() throws Exception {
        EncryptedMigrationPreviewStore firstStore = new EncryptedMigrationPreviewStore(jdbcTemplate, KEY);
        EncryptedMigrationPreviewStore secondStore = new EncryptedMigrationPreviewStore(jdbcTemplate, KEY);
        Instant now = Instant.parse("2026-12-14T22:00:00Z");
        firstStore.save("shared-token", "admin@example.test", 9L, now.plusSeconds(900),
                "package".getBytes(StandardCharsets.UTF_8));
        CountDownLatch start = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> consumeAfter(start, firstStore, now));
            var second = executor.submit(() -> consumeAfter(start, secondStore, now));
            start.countDown();

            assertEquals(1, (first.get() ? 1 : 0) + (second.get() ? 1 : 0));
        }
    }

    private boolean consumeAfter(
            CountDownLatch start, EncryptedMigrationPreviewStore store, Instant now) throws InterruptedException {
        start.await();
        try {
            store.consume("shared-token", "admin@example.test", 9L, now);
            return true;
        } catch (IllegalArgumentException unavailable) {
            return false;
        }
    }

    @Test
    void rejectsInvalidEncryptionKeyConfiguration() {
        assertThrows(IllegalArgumentException.class,
                () -> new EncryptedMigrationPreviewStore(jdbcTemplate, "not-base64"));
        assertThrows(IllegalArgumentException.class,
                () -> new EncryptedMigrationPreviewStore(jdbcTemplate,
                        Base64.getEncoder().encodeToString(new byte[16])));
    }
}
