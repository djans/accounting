package com.cogitosum.dto;

import com.cogitosum.entity.FiscalYear;
import com.cogitosum.entity.FiscalYearStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record FiscalYearDTO(
        Long id,
        String label,
        LocalDate startDate,
        LocalDate endDate,
        FiscalYearStatus status,
        LocalDate closedDate,
        String closedBy,
        BigDecimal netIncome,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        ClosingJournal closingJournal) {

    public static FiscalYearDTO from(FiscalYear fiscalYear) {
        var journal = fiscalYear.getClosingJournal();
        return new FiscalYearDTO(
                fiscalYear.getId(),
                fiscalYear.getLabel(),
                fiscalYear.getStartDate(),
                fiscalYear.getEndDate(),
                fiscalYear.getStatus(),
                fiscalYear.getClosedDate(),
                fiscalYear.getClosedBy(),
                fiscalYear.getNetIncome(),
                fiscalYear.getCreatedAt(),
                fiscalYear.getUpdatedAt(),
                journal == null ? null : new ClosingJournal(
                        journal.getId(), journal.getJournalNumber(), journal.getNarrative()));
    }

    public record ClosingJournal(Long id, String journalNumber, String narrative) {
    }
}
