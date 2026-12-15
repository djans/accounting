package com.cogitosum.repository;

import com.cogitosum.entity.SupplierCreditNote;
import com.cogitosum.entity.SupplierCreditStatus;
import java.time.LocalDate;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface SupplierCreditNoteRepository extends JpaRepository<SupplierCreditNote, Long> {
    Optional<SupplierCreditNote> findByIdAndCompanyId(Long id, Long companyId);
    boolean existsByCompanyIdAndCreditNumber(Long companyId, String creditNumber);
    List<SupplierCreditNote> findByCompanyIdAndSourceBillIdAndStatus(
            Long companyId, Long sourceBillId, SupplierCreditStatus status);
    List<SupplierCreditNote> findAllByCompanyIdOrderByCreditDateDescIdDesc(Long companyId);
    List<SupplierCreditNote> findByCompanyIdAndStatusAndCreditDateBetweenOrderByCreditDateDescIdDesc(
            Long companyId, SupplierCreditStatus status, LocalDate startDate, LocalDate endDate);
    @Query("select coalesce(sum(n.totalAmount), 0) from SupplierCreditNote n "
            + "where n.company.id = :companyId and n.sourceBill.id = :billId "
            + "and n.status = com.cogitosum.entity.SupplierCreditStatus.ISSUED and n.creditDate <= :asOf")
    BigDecimal sumIssuedBySourceBillThroughDate(@Param("companyId") Long companyId,
                                                @Param("billId") Long billId,
                                                @Param("asOf") LocalDate asOf);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select n from SupplierCreditNote n where n.id = :id and n.company.id = :companyId")
    Optional<SupplierCreditNote> findLockedByIdAndCompanyId(
            @Param("id") Long id, @Param("companyId") Long companyId);
}
