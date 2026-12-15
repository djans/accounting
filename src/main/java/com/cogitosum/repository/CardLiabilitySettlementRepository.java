package com.cogitosum.repository;

import com.cogitosum.entity.CardLiabilitySettlement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface CardLiabilitySettlementRepository extends JpaRepository<CardLiabilitySettlement, Long> {
    Optional<CardLiabilitySettlement> findByCompanyIdAndCardAccountIdAndStatementReference(
            Long companyId, Long cardAccountId, String statementReference);
}
