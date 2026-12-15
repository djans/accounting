package com.cogitosum.controller;

import com.cogitosum.dto.TaxFilingPeriodDTO;
import com.cogitosum.entity.TaxFilingPeriod;
import com.cogitosum.service.TaxFilingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/tax-filings")
public class TaxFilingController {

    @Autowired
    private TaxFilingService service;

    @GetMapping
    public List<TaxFilingPeriodDTO> list(@RequestParam(required = false) Long agencyId) {
        return service.getApiPeriods(agencyId);
    }

    @GetMapping("/{id}")
    public ResponseEntity<TaxFilingPeriodDTO> get(@PathVariable Long id) {
        return service.getApiPeriod(id).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping
    public TaxFilingPeriodDTO create(@RequestBody Map<String, Object> body) {
        Long agencyId = requiredNumber(body, "agencyId").longValue();
        LocalDate start = LocalDate.parse(requiredString(body, "periodStart"));
        LocalDate end = LocalDate.parse(requiredString(body, "periodEnd"));
        return apiPeriod(service.createPeriod(agencyId, start, end));
    }

    @PostMapping("/{id}/calculate")
    public TaxFilingPeriodDTO calculate(@PathVariable Long id) {
        return apiPeriod(service.calculate(id));
    }

    @PostMapping("/{id}/file")
    public TaxFilingPeriodDTO file(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, Object> body,
            Authentication authentication) {
        if (body != null && body.containsKey("itcAmount")) {
            throw new IllegalArgumentException("ITC/ITR is calculated from the tax return line totals");
        }
        return apiPeriod(service.file(id, authenticatedActor(authentication)));
    }

    @PostMapping("/{id}/pay")
    public TaxFilingPeriodDTO pay(
            @PathVariable Long id,
            @RequestBody Map<String, Object> body,
            Authentication authentication) {
        String bankAccountNumber = requiredString(body, "bankAccountNumber");
        LocalDate date = LocalDate.parse((String) body.getOrDefault(
                "settlementDate", body.getOrDefault("paymentDate", LocalDate.now().toString())));
        BigDecimal amount = body.get("amount") == null ? null : new BigDecimal(body.get("amount").toString());
        TaxFilingPeriod period = amount == null
                ? service.recordPayment(id, bankAccountNumber, date, authenticatedActor(authentication))
                : service.recordSettlement(id, bankAccountNumber, date, amount, authenticatedActor(authentication));
        return apiPeriod(period);
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<Void> cancel(@PathVariable Long id) {
        service.cancel(id);
        return ResponseEntity.noContent().build();
    }

    private TaxFilingPeriodDTO apiPeriod(TaxFilingPeriod period) {
        return service.getApiPeriod(period.getId()).orElseThrow();
    }

    private String authenticatedActor(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getName())) {
            throw new IllegalStateException("An authenticated user is required for tax filing actions");
        }
        return authentication.getName();
    }

    private Number requiredNumber(Map<String, Object> body, String key) {
        Object value = body.get(key);
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException(key + " is required");
        }
        return number;
    }

    private String requiredString(Map<String, Object> body, String key) {
        Object value = body.get(key);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException(key + " is required");
        }
        return text;
    }
}
