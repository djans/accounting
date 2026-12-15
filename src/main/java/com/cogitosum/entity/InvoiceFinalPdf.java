package com.cogitosum.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.time.LocalDateTime;

@Entity
@Table(name = "invoice_final_pdfs")
public class InvoiceFinalPdf {

    @Id
    @Column(name = "invoice_id", nullable = false)
    private Long invoiceId;

    @JdbcTypeCode(SqlTypes.VARBINARY)
    @Column(name = "pdf_data", nullable = false)
    private byte[] pdfData;

    @Column(name = "pdf_sha256", length = 64)
    private String pdfSha256;

    @Column(name = "created_by", length = 255)
    private String createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    protected InvoiceFinalPdf() {
    }

    public InvoiceFinalPdf(Long invoiceId, byte[] pdfData) {
        this.invoiceId = invoiceId;
        this.pdfData = pdfData == null ? null : pdfData.clone();
        this.pdfSha256 = sha256(this.pdfData);
    }

    public InvoiceFinalPdf(Long invoiceId, byte[] pdfData, String pdfSha256, String createdBy) {
        this.invoiceId = invoiceId;
        this.pdfData = pdfData == null ? null : pdfData.clone();
        this.pdfSha256 = pdfSha256;
        this.createdBy = createdBy;
    }

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }

    public Long getInvoiceId() {
        return invoiceId;
    }

    @JsonIgnore
    public byte[] getPdfData() {
        return pdfData == null ? null : pdfData.clone();
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public String getPdfSha256() {
        return pdfSha256;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    private static String sha256(byte[] content) {
        if (content == null) {
            return null;
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
