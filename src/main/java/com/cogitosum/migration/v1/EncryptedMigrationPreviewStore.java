package com.cogitosum.migration.v1;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

@Service
public class EncryptedMigrationPreviewStore {

    private static final String TABLE = "migration_import_previews";
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    public static final int MAX_PENDING_IMPORTS = 3;

    private final JdbcTemplate jdbcTemplate;
    private final SecureRandom secureRandom = new SecureRandom();
    private final SecretKeySpec encryptionKey;

    public EncryptedMigrationPreviewStore(
            JdbcTemplate jdbcTemplate,
            @Value("${app.database.migration.package-encryption-key:}") String encodedKey) {
        this.jdbcTemplate = jdbcTemplate;
        this.encryptionKey = parseKey(encodedKey);
    }

    public boolean isEncryptionConfigured() {
        return encryptionKey != null;
    }

    public int removeExpiredAndCountActive(Instant now) {
        jdbcTemplate.update("DELETE FROM " + TABLE + " WHERE expires_at_epoch <= ?", now.getEpochSecond());
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + TABLE, Integer.class);
        return count == null ? 0 : count;
    }

    public void save(String token, String requestedBy, long companyId, Instant expiresAt, byte[] packageBytes) {
        requireEncryptionKey();
        String tokenHash = hashToken(token);
        jdbcTemplate.update("""
                INSERT INTO migration_import_previews
                    (token_hash, requested_by, company_id, expires_at_epoch, encrypted_package)
                VALUES (?, ?, ?, ?, ?)
                """, tokenHash, requestedBy, companyId, expiresAt.getEpochSecond(),
                encrypt(packageBytes, tokenHash));
    }

    public byte[] consume(String token, String requestedBy, long companyId, Instant now) {
        requireEncryptionKey();
        String tokenHash = hashToken(token);
        List<StoredPreview> previews = jdbcTemplate.query("""
                SELECT requested_by, company_id, expires_at_epoch, encrypted_package
                FROM migration_import_previews WHERE token_hash = ?
                """, (result, rowNumber) -> new StoredPreview(
                result.getString("requested_by"),
                result.getLong("company_id"),
                result.getLong("expires_at_epoch"),
                result.getBytes("encrypted_package")), tokenHash);
        if (previews.isEmpty()) {
            throw unavailable();
        }

        StoredPreview preview = previews.getFirst();
        if (!requestedBy.equals(preview.requestedBy)) {
            throw unavailable();
        }
        if (preview.expiresAtEpoch <= now.getEpochSecond()) {
            throw unavailable();
        }
        if (preview.companyId != companyId) {
            throw new IllegalStateException(
                    "The selected company changed after validation. Validate the package again.");
        }

        int deleted = jdbcTemplate.update("""
                DELETE FROM migration_import_previews
                WHERE token_hash = ? AND requested_by = ? AND company_id = ? AND expires_at_epoch > ?
                """, tokenHash, requestedBy, companyId, now.getEpochSecond());
        if (deleted != 1) {
            throw unavailable();
        }
        return decrypt(preview.encryptedPackage, tokenHash);
    }

    private SecretKeySpec parseKey(String encodedKey) {
        if (encodedKey == null || encodedKey.isBlank()) {
            return null;
        }
        try {
            byte[] key = Base64.getDecoder().decode(encodedKey.trim());
            if (key.length != 32) {
                throw new IllegalArgumentException(
                        "APP_MIGRATION_PACKAGE_ENCRYPTION_KEY must decode to exactly 32 bytes.");
            }
            return new SecretKeySpec(key, "AES");
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    "APP_MIGRATION_PACKAGE_ENCRYPTION_KEY must be valid Base64 encoding of a 32-byte key.",
                    exception);
        }
    }

    private void requireEncryptionKey() {
        if (encryptionKey == null) {
            throw new IllegalStateException(
                    "Set APP_MIGRATION_PACKAGE_ENCRYPTION_KEY to enable encrypted migration previews.");
        }
    }

    private byte[] encrypt(byte[] plaintext, String tokenHash) {
        byte[] nonce = new byte[NONCE_BYTES];
        secureRandom.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, encryptionKey, new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(tokenHash.getBytes(StandardCharsets.US_ASCII));
            byte[] ciphertext = cipher.doFinal(plaintext);
            return ByteBuffer.allocate(nonce.length + ciphertext.length).put(nonce).put(ciphertext).array();
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("The migration package could not be encrypted.", exception);
        }
    }

    private byte[] decrypt(byte[] encrypted, String tokenHash) {
        if (encrypted == null || encrypted.length <= NONCE_BYTES) {
            throw new IllegalStateException("The stored migration preview is incomplete.");
        }
        byte[] nonce = new byte[NONCE_BYTES];
        byte[] ciphertext = new byte[encrypted.length - NONCE_BYTES];
        ByteBuffer.wrap(encrypted).get(nonce).get(ciphertext);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, encryptionKey, new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(tokenHash.getBytes(StandardCharsets.US_ASCII));
            return cipher.doFinal(ciphertext);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException(
                    "The stored migration preview cannot be decrypted. Confirm that all application instances use the same key.",
                    exception);
        }
    }

    private String hashToken(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available.", exception);
        }
    }

    private IllegalArgumentException unavailable() {
        return new IllegalArgumentException(
                "The migration preview has expired or is not available. Validate the package again.");
    }

    private record StoredPreview(String requestedBy, long companyId, long expiresAtEpoch, byte[] encryptedPackage) {
    }
}
