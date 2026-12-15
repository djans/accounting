package com.cogitosum.repository;

import com.cogitosum.entity.JournalEntry;
import com.cogitosum.entity.JournalStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface JournalEntryRepository extends JpaRepository<JournalEntry, Long> {
    List<JournalEntry> findByAccountId(Long accountId);
    List<JournalEntry> findByAccountIdAndCleared(Long accountId, boolean cleared);
    List<JournalEntry> findByJournalCompanyIdAndAccountId(Long companyId, Long accountId);
    List<JournalEntry> findByJournalCompanyIdAndAccountIdAndCleared(Long companyId, Long accountId, boolean cleared);
    List<JournalEntry> findByJournalCompanyIdAndAccountIdAndClearedAndJournalStatus(
            Long companyId, Long accountId, boolean cleared, JournalStatus status);

    @Query("""
            select entry
            from JournalEntry entry
            where entry.journal.company.id = :companyId
              and entry.journal.status in :statuses
              and entry.journal.journalDate <= :throughDate
              and (entry.account.openingBalanceDate is null
                   or entry.journal.journalDate > entry.account.openingBalanceDate)
            order by entry.journal.journalDate, entry.journal.id, entry.lineNumber
            """)
    List<JournalEntry> findReportEntriesThroughDate(
            @Param("companyId") Long companyId,
            @Param("statuses") List<JournalStatus> statuses,
            @Param("throughDate") LocalDate throughDate);

    @Query("""
            select entry
            from JournalEntry entry
            where entry.journal.company.id = :companyId
              and entry.journal.status in :statuses
              and entry.journal.journalDate between :startDate and :endDate
              and (entry.account.openingBalanceDate is null
                   or entry.journal.journalDate > entry.account.openingBalanceDate)
            order by entry.journal.journalDate, entry.journal.id, entry.lineNumber
            """)
    List<JournalEntry> findReportEntriesBetweenDates(
            @Param("companyId") Long companyId,
            @Param("statuses") List<JournalStatus> statuses,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate);

    @Query("""
            select entry
            from JournalEntry entry
            where entry.journal.company.id = :companyId
              and entry.account.id = :accountId
              and entry.journal.status in :statuses
              and entry.journal.journalDate <= :throughDate
            order by entry.journal.journalDate, entry.journal.id, entry.lineNumber
            """)
    List<JournalEntry> findLedgerEntriesForAccountThroughDate(
            @Param("companyId") Long companyId,
            @Param("accountId") Long accountId,
            @Param("statuses") List<JournalStatus> statuses,
            @Param("throughDate") LocalDate throughDate);

    @Query("""
            select entry.account.id, coalesce(sum(entry.debit), 0), coalesce(sum(entry.credit), 0)
            from JournalEntry entry
            where entry.journal.company.id = :companyId
              and entry.journal.status in :statuses
              and entry.journal.journalDate <= :throughDate
              and (entry.account.openingBalanceDate is null
                   or entry.journal.journalDate > entry.account.openingBalanceDate)
            group by entry.account.id
            """)
    List<Object[]> sumLedgerDebitCreditByAccountThroughDate(
            @Param("companyId") Long companyId,
            @Param("statuses") List<JournalStatus> statuses,
            @Param("throughDate") LocalDate throughDate);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<JournalEntry> findByIdInAndJournalCompanyId(List<Long> ids, Long companyId);
}
