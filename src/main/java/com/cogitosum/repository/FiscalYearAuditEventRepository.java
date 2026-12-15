package com.cogitosum.repository;

import com.cogitosum.entity.FiscalYearAuditEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FiscalYearAuditEventRepository extends JpaRepository<FiscalYearAuditEvent, Long> {
    boolean existsByFiscalYearIdAndCompanyId(Long fiscalYearId, Long companyId);

    List<FiscalYearAuditEvent> findByFiscalYearIdAndCompanyIdOrderByOccurredAtDescIdDesc(
            Long fiscalYearId, Long companyId);
}
