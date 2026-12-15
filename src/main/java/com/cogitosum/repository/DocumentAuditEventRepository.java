package com.cogitosum.repository;

import com.cogitosum.entity.DocumentAuditEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface DocumentAuditEventRepository extends JpaRepository<DocumentAuditEvent, Long> {

    List<DocumentAuditEvent> findAllByCompanyIdAndInvoiceIdOrderByOccurredAtDesc(
            Long companyId, Long invoiceId);

    List<DocumentAuditEvent> findAllByCompanyIdAndBillIdOrderByOccurredAtDesc(
            Long companyId, Long billId);
}
