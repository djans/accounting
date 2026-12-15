package com.cogitosum.repository;

import com.cogitosum.entity.SalesQuote;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SalesQuoteRepository extends JpaRepository<SalesQuote, Long> {
    List<SalesQuote> findAllByCompanyIdOrderByQuoteDateDescQuoteNumberDesc(Long companyId);
    Optional<SalesQuote> findByIdAndCompanyId(Long id, Long companyId);
    Optional<SalesQuote> findTopByCompanyIdOrderByIdDesc(Long companyId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select quote from SalesQuote quote where quote.id = :id and quote.company.id = :companyId")
    Optional<SalesQuote> findLockedByIdAndCompanyId(@Param("id") Long id, @Param("companyId") Long companyId);
}
