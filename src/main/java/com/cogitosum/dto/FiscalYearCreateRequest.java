package com.cogitosum.dto;

import java.time.LocalDate;

public record FiscalYearCreateRequest(String label, LocalDate startDate, LocalDate endDate) {
}
