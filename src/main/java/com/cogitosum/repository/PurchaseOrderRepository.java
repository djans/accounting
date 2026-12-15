package com.cogitosum.repository;

import com.cogitosum.entity.PurchaseOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, Long> {
    Optional<PurchaseOrder> findByIdAndCompanyId(Long id, Long companyId);
    List<PurchaseOrder> findAllByCompanyIdOrderByOrderDateDescIdDesc(Long companyId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PurchaseOrder p where p.id = :id and p.company.id = :companyId")
    Optional<PurchaseOrder> findLockedByIdAndCompanyId(@Param("id") Long id,
                                                       @Param("companyId") Long companyId);
    boolean existsByCompanyIdAndOrderNumber(Long companyId, String orderNumber);
}
