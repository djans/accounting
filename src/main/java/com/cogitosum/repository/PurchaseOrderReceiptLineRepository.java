package com.cogitosum.repository;

import com.cogitosum.entity.PurchaseOrderReceiptLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;

public interface PurchaseOrderReceiptLineRepository extends JpaRepository<PurchaseOrderReceiptLine, Long> {
    @Query("select coalesce(sum(l.quantity), 0) from PurchaseOrderReceiptLine l "
            + "where l.purchaseOrderLine.id = :orderLineId and l.receipt.company.id = :companyId "
            + "and l.receipt.status = 'RECEIVED'")
    BigDecimal receivedQuantity(@Param("companyId") Long companyId, @Param("orderLineId") Long orderLineId);

    @Query("select coalesce(sum(l.receivedAmount), 0) from PurchaseOrderReceiptLine l "
            + "where l.purchaseOrderLine.id = :orderLineId and l.receipt.company.id = :companyId "
            + "and l.receipt.status = 'RECEIVED'")
    BigDecimal receivedAmount(@Param("companyId") Long companyId, @Param("orderLineId") Long orderLineId);
}
