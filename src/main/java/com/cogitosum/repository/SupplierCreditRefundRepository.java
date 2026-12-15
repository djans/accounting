package com.cogitosum.repository;

import com.cogitosum.entity.SupplierCreditRefund;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;
import java.time.LocalDate;

public interface SupplierCreditRefundRepository extends JpaRepository<SupplierCreditRefund, Long> {
    boolean existsByCompanyIdAndReference(Long companyId, String reference);
    @Query("select coalesce(sum(r.amount), 0) from SupplierCreditRefund r "
            + "where r.company.id = :companyId and r.creditNote.id = :creditNoteId")
    BigDecimal sumForCredit(@Param("companyId") Long companyId, @Param("creditNoteId") Long creditNoteId);
    @Query("select coalesce(sum(r.amount), 0) from SupplierCreditRefund r "
            + "where r.company.id = :companyId and r.creditNote.sourceBill.id = :billId "
            + "and r.refundDate <= :asOf")
    BigDecimal sumBySourceBillThroughDate(@Param("companyId") Long companyId,
                                          @Param("billId") Long billId,
                                          @Param("asOf") LocalDate asOf);
}
