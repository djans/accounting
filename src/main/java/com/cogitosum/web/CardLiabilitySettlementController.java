package com.cogitosum.web;

import com.cogitosum.entity.CardLiabilitySettlement;
import com.cogitosum.service.CardLiabilitySettlementService;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/card-liability-settlements")
public class CardLiabilitySettlementController {
    private final CardLiabilitySettlementService settlementService;

    public CardLiabilitySettlementController(CardLiabilitySettlementService settlementService) {
        this.settlementService = settlementService;
    }

    @PostMapping
    public CardLiabilitySettlement settle(@RequestBody SettlementRequest request) {
        return settlementService.settle(request.cardAccountId(), request.bankAccountId(),
                request.settlementDate(), request.amount(), request.statementReference());
    }

    public record SettlementRequest(Long cardAccountId, Long bankAccountId, LocalDate settlementDate,
                                    BigDecimal amount, String statementReference) {}
}
