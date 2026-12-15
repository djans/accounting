package com.cogitosum.repository;

import com.cogitosum.entity.DocumentAttachment;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface DocumentAttachmentRepository extends JpaRepository<DocumentAttachment, Long> {

    List<DocumentAttachment> findAllByCompanyIdAndInvoiceIdOrderByCreatedAtDesc(Long companyId, Long invoiceId);

    List<DocumentAttachment> findAllByCompanyIdAndBillIdOrderByCreatedAtDesc(Long companyId, Long billId);

    Optional<DocumentAttachment> findByIdAndCompanyIdAndInvoiceId(Long id, Long companyId, Long invoiceId);

    Optional<DocumentAttachment> findByIdAndCompanyIdAndBillId(Long id, Long companyId, Long billId);

    long countByCompanyId(Long companyId);

    @Query("select coalesce(sum(attachment.contentLength), 0) "
            + "from DocumentAttachment attachment where attachment.company.id = :companyId")
    Long sumContentLengthByCompanyId(@Param("companyId") Long companyId);
}
