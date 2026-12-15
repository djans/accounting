package com.cogitosum.repository;

import com.cogitosum.entity.SupplierCreditAllocation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;
import java.time.LocalDate;

public interface SupplierCreditAllocationRepository extends JpaRepository<SupplierCreditAllocation, Long> {
    @Query("select coalesce(sum(a.amount), 0) from SupplierCreditAllocation a "
            + "where a.company.id = :companyId and a.creditNote.id = :creditNoteId")
    BigDecimal sumForCredit(@Param("companyId") Long companyId, @Param("creditNoteId") Long creditNoteId);
    @Query("select coalesce(sum(a.amount), 0) from SupplierCreditAllocation a "
            + "where a.company.id = :companyId and a.targetBill.id = :billId")
    BigDecimal sumForBill(@Param("companyId") Long companyId, @Param("billId") Long billId);
    @Query("select coalesce(sum(a.amount), 0) from SupplierCreditAllocation a "
            + "where a.company.id = :companyId and a.creditNote.sourceBill.id = :billId "
            + "and a.targetBill.id <> :billId and a.allocationDate <= :asOf")
    BigDecimal sumAllocatedFromSourceBillThroughDate(@Param("companyId") Long companyId,
                                                      @Param("billId") Long billId,
                                                      @Param("asOf") LocalDate asOf);
    @Query("select coalesce(sum(a.amount), 0) from SupplierCreditAllocation a "
            + "where a.company.id = :companyId and a.targetBill.id = :billId "
            + "and a.creditNote.sourceBill.id <> :billId and a.allocationDate <= :asOf")
    BigDecimal sumAllocatedToBillThroughDate(@Param("companyId") Long companyId,
                                              @Param("billId") Long billId,
                                              @Param("asOf") LocalDate asOf);
}
