package com.cogitosum.dto;

import com.cogitosum.entity.TaxFilingStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record TaxFilingPeriodDTO(
        Long id,
        Long agencyId,
        String agencyCode,
        String agencyName,
        LocalDate periodStart,
        LocalDate periodEnd,
        TaxFilingStatus status,
        BigDecimal taxCollected,
        BigDecimal taxItc,
        BigDecimal netOwing,
        LocalDate filedDate,
        LocalDate paidDate,
        Long filingJournalId,
        Long paymentJournalId,
        List<TaxFilingSettlementDTO> settlements) {
}
