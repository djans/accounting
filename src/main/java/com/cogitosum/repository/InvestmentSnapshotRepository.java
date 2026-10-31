package com.cogitosum.repository;

import com.cogitosum.entity.InvestmentSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface InvestmentSnapshotRepository extends JpaRepository<InvestmentSnapshot, Long> {

    @Query("""
            select distinct snapshot
            from InvestmentSnapshot snapshot
            left join fetch snapshot.positions
            where snapshot.company.id = :companyId
            order by snapshot.snapshotDate desc, snapshot.id desc
            """)
    List<InvestmentSnapshot> findAllForCompanyWithPositions(@Param("companyId") Long companyId);

    @Query("""
            select distinct snapshot
            from InvestmentSnapshot snapshot
            left join fetch snapshot.positions
            where snapshot.company.id = :companyId
              and snapshot.institution.id = :institutionId
            order by snapshot.snapshotDate asc, snapshot.id asc
            """)
    List<InvestmentSnapshot> findForInstitutionWithPositions(
            @Param("companyId") Long companyId, @Param("institutionId") Long institutionId);

    @Query("""
            select count(snapshot) > 0
            from InvestmentSnapshot snapshot
            where snapshot.company.id = :companyId
              and snapshot.institution.id = :institutionId
              and snapshot.snapshotDate = :snapshotDate
            """)
    boolean existsForInstitutionOnDate(@Param("companyId") Long companyId,
                                       @Param("institutionId") Long institutionId,
                                       @Param("snapshotDate") LocalDate snapshotDate);

    @Query("""
            select case when count(snapshot) > 0 then true else false end
            from InvestmentSnapshot snapshot
            where snapshot.company.id = :companyId and snapshot.institution.id = :institutionId
            """)
    boolean hasHistoryForInstitution(@Param("companyId") Long companyId,
                                     @Param("institutionId") Long institutionId);
}
