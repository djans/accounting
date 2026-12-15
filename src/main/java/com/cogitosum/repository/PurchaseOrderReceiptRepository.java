package com.cogitosum.repository;

import com.cogitosum.entity.PurchaseOrderReceipt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PurchaseOrderReceiptRepository extends JpaRepository<PurchaseOrderReceipt, Long> {
    Optional<PurchaseOrderReceipt> findByIdAndCompanyId(Long id, Long companyId);
}
