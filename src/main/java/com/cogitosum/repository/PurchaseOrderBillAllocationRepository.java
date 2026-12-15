package com.cogitosum.repository;

import com.cogitosum.entity.PurchaseOrderBillAllocation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;

public interface PurchaseOrderBillAllocationRepository extends JpaRepository<PurchaseOrderBillAllocation, Long> {
    boolean existsByCompanyIdAndBillId(Long companyId, Long billId);
    @Query("select coalesce(sum(a.quantity), 0) from PurchaseOrderBillAllocation a "
            + "where a.company.id = :companyId and a.purchaseOrderLine.id = :orderLineId "
            + "and a.bill.status <> com.cogitosum.entity.BillStatus.CANCELLED")
    BigDecimal invoicedQuantity(@Param("companyId") Long companyId, @Param("orderLineId") Long orderLineId);

    @Query("select coalesce(sum(a.totalAmount), 0) from PurchaseOrderBillAllocation a "
            + "where a.company.id = :companyId and a.purchaseOrderLine.id = :orderLineId "
            + "and a.bill.status <> com.cogitosum.entity.BillStatus.CANCELLED")
    BigDecimal invoicedAmount(@Param("companyId") Long companyId, @Param("orderLineId") Long orderLineId);

    List<PurchaseOrderBillAllocation> findAllByCompanyIdAndPurchaseOrderId(Long companyId, Long purchaseOrderId);
}
