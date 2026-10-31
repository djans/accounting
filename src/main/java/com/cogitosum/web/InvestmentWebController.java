package com.cogitosum.web;

import com.cogitosum.entity.InvestmentInstitution;
import com.cogitosum.entity.InvestmentInstitutionType;
import com.cogitosum.service.InvestmentService;
import com.cogitosum.service.InvestmentService.ChartPoint;
import com.cogitosum.service.InvestmentService.CurrentPosition;
import com.cogitosum.service.InvestmentService.HistoryData;
import com.cogitosum.service.InvestmentService.PositionInput;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/investments")
public class InvestmentWebController {

    private final InvestmentService investmentService;
    private final MessageSource messageSource;

    public InvestmentWebController(InvestmentService investmentService, MessageSource messageSource) {
        this.investmentService = investmentService;
        this.messageSource = messageSource;
    }

    @GetMapping
    public String dashboard(@RequestParam(required = false) Long institutionId,
                            @RequestParam(required = false) String chartSelection,
                            @RequestParam(required = false) String period,
                            Model model) {
        Long requestedInstitutionId = institutionId;
        String totalCurrency = null;
        if (chartSelection != null) {
            if (chartSelection.startsWith("total:")) {
                totalCurrency = chartSelection.substring("total:".length());
                if (totalCurrency.isBlank()) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A currency is required");
                }
            } else {
                try {
                    requestedInstitutionId = Long.valueOf(chartSelection);
                } catch (NumberFormatException exception) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid chart selection", exception);
                }
            }
        }
        InvestmentService.DashboardData dashboard;
        try {
            dashboard = investmentService.getDashboard(requestedInstitutionId, totalCurrency, period);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception.getMessage(), exception);
        }
        model.addAttribute("dashboard", dashboard);
        model.addAttribute("active", "investments");
        model.addAttribute("chartSelection", dashboard.selectedTotalCurrency() == null
                ? String.valueOf(dashboard.selectedInstitutionId())
                : "total:" + dashboard.selectedTotalCurrency());
        model.addAttribute("chartDates", dashboard.chartPoints().stream()
                .map(point -> point.date().toString()).collect(Collectors.joining(",")));
        model.addAttribute("chartValues", dashboard.chartPoints().stream()
                .map(point -> point.marketValue().toPlainString()).collect(Collectors.joining(",")));
        String chartCurrency = dashboard.selectedTotalCurrency();
        if (chartCurrency == null) {
            chartCurrency = dashboard.institutions().stream()
                    .filter(item -> item.getId().equals(dashboard.selectedInstitutionId()))
                    .map(InvestmentInstitution::getCurrency).findFirst().orElse("");
        }
        model.addAttribute("chartCurrency", chartCurrency);
        return "investments/dashboard";
    }

    @GetMapping("/institutions")
    public String institutions(@RequestParam(required = false) Long edit, Model model) {
        InvestmentInstitution form = edit == null ? new InvestmentInstitution()
                : investmentService.findInstitution(edit).orElseGet(InvestmentInstitution::new);
        model.addAttribute("institutions", investmentService.findInstitutions());
        model.addAttribute("institution", form);
        model.addAttribute("institutionTypes", InvestmentInstitutionType.values());
        model.addAttribute("editing", form.getId() != null);
        model.addAttribute("active", "investment-institutions");
        return "investments/institutions";
    }

    @PostMapping("/institutions")
    public String saveInstitution(@ModelAttribute InvestmentInstitution form,
                                  RedirectAttributes attributes) {
        try {
            investmentService.saveInstitution(form);
            attributes.addFlashAttribute("flashSuccess", message("investment.institution.saved"));
        } catch (IllegalArgumentException exception) {
            attributes.addFlashAttribute("flashError", exception.getMessage());
        }
        return "redirect:/investments/institutions";
    }

    @PostMapping("/institutions/{id}")
    public String updateInstitution(@PathVariable Long id,
                                    @ModelAttribute InvestmentInstitution form,
                                    RedirectAttributes attributes) {
        form.setId(id);
        return saveInstitution(form, attributes);
    }

    @GetMapping("/positions")
    public String positions(Model model) {
        HistoryData history = investmentService.getHistoryData();
        model.addAttribute("history", history);
        Map<String, BigDecimal> marketValueTotals = history.currentPositions().stream()
                .collect(Collectors.groupingBy(CurrentPosition::currency, TreeMap::new,
                        Collectors.reducing(BigDecimal.ZERO, CurrentPosition::marketValue, BigDecimal::add)));
        model.addAttribute("marketValueTotals", marketValueTotals);
        model.addAttribute("today", LocalDate.now());
        model.addAttribute("active", "investment-positions");
        return "investments/positions";
    }

    @PostMapping("/positions/manual")
    public String saveManualSnapshot(@RequestParam Long institutionId,
                                     @RequestParam LocalDate snapshotDate,
                                     @RequestParam(required = false) List<String> symbol,
                                     @RequestParam(required = false) List<String> description,
                                     @RequestParam(required = false) List<String> quantity,
                                     @RequestParam(required = false) List<String> averageUnitCost,
                                     @RequestParam(required = false) List<String> acquisitionValue,
                                     @RequestParam(required = false) List<String> marketPrice,
                                     @RequestParam(required = false) List<String> marketValue,
                                     @RequestParam(required = false) List<String> accruedInterest,
                                     @RequestParam(required = false) List<String> dayChangeAmount,
                                     RedirectAttributes attributes) {
        try {
            int size = validatePositionColumns(symbol, description, quantity, averageUnitCost, acquisitionValue,
                    marketPrice, marketValue, accruedInterest, dayChangeAmount);
            List<PositionInput> positions = java.util.stream.IntStream.range(0, size)
                    .mapToObj(index -> new PositionInput(
                            symbol.get(index), description.get(index),
                            decimal(quantity.get(index), "Quantity"),
                            decimal(averageUnitCost.get(index), "Average unit cost"),
                            decimal(acquisitionValue.get(index), "Acquisition value"),
                            decimal(marketPrice.get(index), "Market price"),
                            decimal(marketValue.get(index), "Market value"),
                            decimal(accruedInterest.get(index), "Accrued interest", true),
                            decimal(dayChangeAmount.get(index), "Daily change", true),
                            null, null, null, null))
                    .toList();
            investmentService.recordManualSnapshot(institutionId, snapshotDate, positions);
            attributes.addFlashAttribute("flashSuccess", message("investment.snapshot.saved"));
        } catch (IllegalArgumentException exception) {
            attributes.addFlashAttribute("flashError", exception.getMessage());
        }
        return "redirect:/investments/positions";
    }

    @PostMapping("/positions/manual-bank")
    public String saveManualBankBalance(@RequestParam Long institutionId,
                                        @RequestParam LocalDate snapshotDate,
                                        @RequestParam BigDecimal bankBalance,
                                        RedirectAttributes attributes) {
        try {
            investmentService.recordBankBalance(institutionId, snapshotDate, bankBalance);
            attributes.addFlashAttribute("flashSuccess", message("investment.snapshot.bankSaved"));
        } catch (IllegalArgumentException exception) {
            attributes.addFlashAttribute("flashError", exception.getMessage());
        }
        return "redirect:/investments/positions";
    }

    @PostMapping("/positions/import")
    public String importCsv(@RequestParam LocalDate snapshotDate,
                            @RequestParam("file") MultipartFile file,
                            RedirectAttributes attributes) {
        try {
            int count = investmentService.importCsv(file, snapshotDate);
            attributes.addFlashAttribute("flashSuccess",
                    message("investment.snapshot.imported", count));
        } catch (IllegalArgumentException exception) {
            attributes.addFlashAttribute("flashError", exception.getMessage());
        }
        return "redirect:/investments/positions";
    }

    @PostMapping("/transfers")
    public String recordTransfer(@RequestParam Long fromInstitutionId,
                                 @RequestParam Long toInstitutionId,
                                 @RequestParam LocalDate transferDate,
                                 @RequestParam BigDecimal amount,
                                 @RequestParam(required = false) String symbol,
                                 @RequestParam(required = false) String quantity,
                                 @RequestParam(required = false) String notes,
                                 RedirectAttributes attributes) {
        try {
            investmentService.recordTransfer(fromInstitutionId, toInstitutionId, transferDate, amount,
                    symbol, decimal(quantity, "Transferred quantity", true), notes);
            attributes.addFlashAttribute("flashSuccess", message("investment.transfer.saved"));
        } catch (IllegalArgumentException exception) {
            attributes.addFlashAttribute("flashError", exception.getMessage());
        }
        return "redirect:/investments/positions";
    }

    private int validatePositionColumns(List<String>... columns) {
        if (columns[0] == null || columns[0].isEmpty()) {
            throw new IllegalArgumentException("Add at least one investment position");
        }
        int size = columns[0].size();
        if (size > 500) {
            throw new IllegalArgumentException("A manual snapshot is limited to 500 positions");
        }
        for (List<String> column : columns) {
            if (column == null || column.size() != size) {
                throw new IllegalArgumentException("Investment position fields do not match");
            }
        }
        return size;
    }

    private BigDecimal decimal(String value, String label) {
        return decimal(value, label, false);
    }

    private BigDecimal decimal(String value, String label, boolean optional) {
        if (value == null || value.isBlank()) {
            if (optional) {
                return null;
            }
            throw new IllegalArgumentException(label + " is required");
        }
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(label + " is invalid", exception);
        }
    }

    private String message(String key, Object... arguments) {
        return messageSource.getMessage(key, arguments, LocaleContextHolder.getLocale());
    }
}
