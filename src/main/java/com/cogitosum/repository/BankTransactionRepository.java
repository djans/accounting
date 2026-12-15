package com.cogitosum.repository;

import com.cogitosum.entity.BankTransaction;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface BankTransactionRepository extends JpaRepository<BankTransaction, Long> {
    boolean existsByCompanyIdAndBankAccountIdAndSourceHash(Long companyId, Long bankAccountId, String sourceHash);

    List<BankTransaction> findByCompanyIdAndBankAccountIdAndSourceRowHashIn(
            Long companyId, Long bankAccountId, Collection<String> sourceRowHashes);

    List<BankTransaction> findByCompanyIdAndBankAccountIdAndReconciledFalseOrderByTransactionDateAscIdAsc(
            Long companyId, Long bankAccountId);

    List<BankTransaction> findByCompanyIdAndBankAccountIdOrderByTransactionDateDescIdDesc(
            Long companyId, Long bankAccountId);

    java.util.Optional<BankTransaction> findByIdAndCompanyId(Long id, Long companyId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select transaction from BankTransaction transaction "
            + "where transaction.id = :id and transaction.company.id = :companyId")
    java.util.Optional<BankTransaction> findLockedByIdAndCompanyId(
            @Param("id") Long id, @Param("companyId") Long companyId);

    boolean existsByMatchedJournalEntryId(Long journalEntryId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<BankTransaction> findByIdInAndCompanyIdAndBankAccountId(
            Collection<Long> ids, Long companyId, Long bankAccountId);
}
