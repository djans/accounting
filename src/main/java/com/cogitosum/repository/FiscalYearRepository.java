package com.cogitosum.repository;

import com.cogitosum.entity.FiscalYear;
import com.cogitosum.entity.FiscalYearStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface FiscalYearRepository extends JpaRepository<FiscalYear, Long> {
    List<FiscalYear> findByStatus(FiscalYearStatus status);

    // Fiscal years whose [startDate, endDate] range contains the given date.
    List<FiscalYear> findByStartDateLessThanEqualAndEndDateGreaterThanEqual(LocalDate start, LocalDate end);
    Optional<FiscalYear> findByIdAndCompanyId(Long id, Long companyId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select fiscalYear from FiscalYear fiscalYear "
            + "where fiscalYear.id = :id and fiscalYear.company.id = :companyId")
    Optional<FiscalYear> findLockedByIdAndCompanyId(
            @Param("id") Long id, @Param("companyId") Long companyId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select fiscalYear from FiscalYear fiscalYear "
            + "where fiscalYear.company.id = :companyId "
            + "and fiscalYear.status = :status "
            + "and fiscalYear.startDate <= :date and fiscalYear.endDate >= :date")
    Optional<FiscalYear> findLockedByCompanyIdAndStatusCoveringDate(
            @Param("companyId") Long companyId,
            @Param("status") FiscalYearStatus status,
            @Param("date") LocalDate date);

    List<FiscalYear> findAllByCompanyId(Long companyId);
    List<FiscalYear> findByCompanyIdAndStatus(Long companyId, FiscalYearStatus status);
}
