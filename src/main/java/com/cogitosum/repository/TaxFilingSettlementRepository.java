package com.cogitosum.repository;

import com.cogitosum.entity.TaxFilingSettlement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface TaxFilingSettlementRepository extends JpaRepository<TaxFilingSettlement, Long> {
    List<TaxFilingSettlement> findByCompanyIdAndPeriodIdOrderBySettlementDateAscIdAsc(
            Long companyId, Long periodId);
}
