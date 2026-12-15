package com.cogitosum.dto;

import com.cogitosum.entity.TaxFilingSettlementType;
import java.math.BigDecimal;
import java.time.LocalDate;

public record TaxFilingSettlementDTO(
        Long id,
        TaxFilingSettlementType type,
        BigDecimal amount,
        LocalDate settlementDate,
        String bankAccountNumber,
        Long journalId,
        String postedBy) {
}
