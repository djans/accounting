package com.cogitosum.service;

import java.math.BigDecimal;

public record TaxRegime(
        String code,
        String label,
        BigDecimal gstRate,
        BigDecimal hstRate,
        BigDecimal qstRate,
        BigDecimal otherRate) {
    public TaxRegime(String code, String label, BigDecimal gstRate, BigDecimal hstRate, BigDecimal qstRate) {
        this(code, label, gstRate, hstRate, qstRate, BigDecimal.ZERO);
    }
}
