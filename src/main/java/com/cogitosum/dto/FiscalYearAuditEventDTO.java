package com.cogitosum.dto;

import com.cogitosum.entity.FiscalYearAuditEvent;
import com.cogitosum.entity.FiscalYearAuditEventType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record FiscalYearAuditEventDTO(
        Long id,
        FiscalYearAuditEventType eventType,
        LocalDate eventDate,
        LocalDateTime occurredAt,
        String actor,
        String fiscalYearLabel,
        LocalDate fiscalYearStartDate,
        LocalDate fiscalYearEndDate,
        BigDecimal netIncome,
        String journalNumber) {

    public static FiscalYearAuditEventDTO from(FiscalYearAuditEvent event) {
        return new FiscalYearAuditEventDTO(
                event.getId(),
                event.getEventType(),
                event.getEventDate(),
                event.getOccurredAt(),
                event.getActor(),
                event.getFiscalYearLabel(),
                event.getFiscalYearStartDate(),
                event.getFiscalYearEndDate(),
                event.getNetIncome(),
                event.getJournalNumber());
    }
}
