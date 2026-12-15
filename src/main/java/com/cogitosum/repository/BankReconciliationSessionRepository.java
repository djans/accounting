package com.cogitosum.repository;

import com.cogitosum.entity.BankReconciliationSession;
import com.cogitosum.entity.BankReconciliationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.stereotype.Repository;
import jakarta.persistence.LockModeType;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface BankReconciliationSessionRepository extends JpaRepository<BankReconciliationSession, Long> {
    Optional<BankReconciliationSession> findFirstByCompanyIdAndBankAccountIdOrderByStatementDateDescIdDesc(
            Long companyId, Long bankAccountId);

    Optional<BankReconciliationSession>
    findFirstByCompanyIdAndBankAccountIdAndStatementDateLessThanEqualOrderByStatementDateDescIdDesc(
            Long companyId, Long bankAccountId, LocalDate statementDate);

    Optional<BankReconciliationSession> findByIdAndCompanyId(Long id, Long companyId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("""
            select session from BankReconciliationSession session
            where session.id = :id and session.company.id = :companyId
            """)
    Optional<BankReconciliationSession> findLockedByIdAndCompanyId(
            @org.springframework.data.repository.query.Param("id") Long id,
            @org.springframework.data.repository.query.Param("companyId") Long companyId);

    Optional<BankReconciliationSession>
    findFirstByCompanyIdAndBankAccountIdAndStatusOrderByStatementDateDescIdDesc(
            Long companyId, Long bankAccountId, BankReconciliationStatus status);

    Optional<BankReconciliationSession>
    findFirstByCompanyIdAndBankAccountIdAndStatementDateLessThanEqualAndStatusOrderByStatementDateDescIdDesc(
            Long companyId, Long bankAccountId, LocalDate statementDate, BankReconciliationStatus status);

    List<BankReconciliationSession> findByCompanyIdAndBankAccountIdOrderByStatementDateDescIdDesc(
            Long companyId, Long bankAccountId);

    @EntityGraph(attributePaths = "bankAccount")
    List<BankReconciliationSession> findByCompanyIdOrderByStatementDateDescIdDesc(Long companyId);
}
