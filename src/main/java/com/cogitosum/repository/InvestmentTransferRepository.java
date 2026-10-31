package com.cogitosum.repository;

import com.cogitosum.entity.InvestmentTransfer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface InvestmentTransferRepository extends JpaRepository<InvestmentTransfer, Long> {

    @Query("""
            select transfer
            from InvestmentTransfer transfer
            join fetch transfer.fromInstitution
            join fetch transfer.toInstitution
            where transfer.company.id = :companyId
            order by transfer.transferDate desc, transfer.id desc
            """)
    List<InvestmentTransfer> findAllForCompany(@Param("companyId") Long companyId);

    @Query("""
            select case when count(transfer) > 0 then true else false end
            from InvestmentTransfer transfer
            where transfer.company.id = :companyId
              and (transfer.fromInstitution.id = :institutionId
                   or transfer.toInstitution.id = :institutionId)
            """)
    boolean hasHistoryForInstitution(@Param("companyId") Long companyId,
                                     @Param("institutionId") Long institutionId);
}
