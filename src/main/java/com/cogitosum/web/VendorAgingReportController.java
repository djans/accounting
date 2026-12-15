package com.cogitosum.web;

import com.cogitosum.service.VendorAgingReportService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/purchase-reports")
public class VendorAgingReportController {
    private final VendorAgingReportService reportService;

    public VendorAgingReportController(VendorAgingReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping("/vendor-aging")
    public VendorAgingReportService.AgingReport vendorAging(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return reportService.getAgingReport(asOf);
    }
}
