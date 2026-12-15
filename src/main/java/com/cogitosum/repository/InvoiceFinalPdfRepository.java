package com.cogitosum.repository;

import com.cogitosum.entity.InvoiceFinalPdf;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;

@Repository
public interface InvoiceFinalPdfRepository extends JpaRepository<InvoiceFinalPdf, Long> {

    @Modifying
    @Query(value = """
            INSERT INTO invoice_final_pdfs (invoice_id, pdf_data, pdf_sha256, created_by, created_at)
            VALUES (:invoiceId, :pdfData, :pdfSha256, :createdBy, :createdAt)
            """, nativeQuery = true)
    void insertFinalSnapshot(@Param("invoiceId") Long invoiceId, @Param("pdfData") byte[] pdfData,
                             @Param("pdfSha256") String pdfSha256, @Param("createdBy") String createdBy,
                             @Param("createdAt") LocalDateTime createdAt);
}
