package com.cogitosum.web;

import com.cogitosum.entity.AccountCategory;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.JournalEntry;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.service.BankReconciliationService;
import com.cogitosum.service.BankReconciliationReportPdfService;
import com.cogitosum.service.GeneralJournalService;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Controller
public class ReconcileWebController {

    private final BankReconciliationService reconciliationService;
    private final BankReconciliationReportPdfService reportPdfService;
    private final GeneralJournalService journalService;
    private final MessageSource messageSource;

    public ReconcileWebController(BankReconciliationService reconciliationService,
                                  BankReconciliationReportPdfService reportPdfService,
                                  GeneralJournalService journalService,
                                  MessageSource messageSource) {
        this.reconciliationService = reconciliationService;
        this.reportPdfService = reportPdfService;
        this.journalService = journalService;
        this.messageSource = messageSource;
    }

    @GetMapping("/reconcile")
    public String reconcile(Model model) {
        model.addAttribute("rows", reconciliationService.getBankAccounts());
        model.addAttribute("active", "reconcile");
        return "reconcile";
    }

    @GetMapping("/reconcile/reports")
    public String reports(Model model) {
        model.addAttribute("sessions", reportPdfService.getCompanySessions());
        model.addAttribute("active", "reconciliation-reports");
        return "reconcile_reports";
    }

    @GetMapping("/reconcile/sessions/{id}/report.pdf")
    public ResponseEntity<byte[]> downloadReport(@PathVariable Long id) {
        return reportPdfService.getPdfReport(id)
                .map(report -> ResponseEntity.ok()
                        .contentType(MediaType.APPLICATION_PDF)
                        .header(HttpHeaders.CONTENT_DISPOSITION,
                                ContentDisposition.attachment().filename(report.filename()).build().toString())
                        .body(report.content()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/reconcile/account/{id}")
    public String reconcileAccount(@PathVariable Long id, Model model, RedirectAttributes redirectAttributes) {
        try {
            ChartOfAccount account = reconciliationService.getBankAccount(id);
            List<JournalEntry> entries = reconciliationService.getEligibleJournalEntries(id);
            model.addAttribute("account", account);
            model.addAttribute("journalEntries", entries);
            model.addAttribute("bankTransactions", reconciliationService.getImportedTransactions(id));
            model.addAttribute("categorizationAccounts", reconciliationService.getCategorizationAccounts());
            model.addAttribute("openingBalance", reconciliationService.getOpeningBalance(id));
            model.addAttribute("statementDate", LocalDate.now());
            model.addAttribute("active", "reconcile");
            return "reconcile_details";
        } catch (IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("flashError", ex.getMessage());
            return "redirect:/reconcile";
        }
    }

    @PostMapping("/reconcile/account/{id}/import")
    public String importStatement(@PathVariable Long id, @RequestParam("file") MultipartFile file,
                                  RedirectAttributes redirectAttributes) {
        try {
            if (file == null || file.isEmpty()) {
                throw new IllegalArgumentException("Choose a bank statement file");
            }
            String filename = file.getOriginalFilename();
            if (filename == null) {
                throw new IllegalArgumentException("The bank statement filename is missing");
            }
            String extension = filename.substring(filename.lastIndexOf('.') + 1).toLowerCase(java.util.Locale.ROOT);
            var result = switch (extension) {
                case "csv" -> reconciliationService.importCsv(id, file.getBytes());
                case "ofx", "qfx" -> reconciliationService.importOfx(id, file.getBytes());
                default -> throw new IllegalArgumentException("Choose a CSV, OFX, or QFX file");
            };
            redirectAttributes.addFlashAttribute("flashSuccess",
                    "Imported " + result.importedCount() + " bank transactions");
        } catch (Exception exception) {
            redirectAttributes.addFlashAttribute("flashError", "Bank import failed: " + exception.getMessage());
        }
        return "redirect:/reconcile/account/" + id;
    }

    @PostMapping("/reconcile/transactions/{id}/review-category")
    public String reviewSuggestedCategory(@PathVariable Long id, @RequestParam Long accountId,
                                          RedirectAttributes redirectAttributes) {
        try {
            reconciliationService.reviewSuggestedCategory(id);
            redirectAttributes.addFlashAttribute("flashSuccess", "Suggested category reviewed");
        } catch (IllegalArgumentException exception) {
            redirectAttributes.addFlashAttribute("flashError", exception.getMessage());
        }
        return "redirect:/reconcile/account/" + accountId;
    }

    @GetMapping("/reconcile/rules")
    public String categorizationRules(Model model) {
        populateCategorizationRulesModel(model);
        model.addAttribute("active", "reconcile");
        return "reconcile_rules";
    }

    @GetMapping("/reconcile/rules/from-journal/{journalId}")
    public String categorizationRuleFromJournal(@PathVariable Long journalId, Model model,
                                               RedirectAttributes redirectAttributes) {
        Optional<GeneralJournal> source = journalService.getJournalById(journalId);
        if (source.isEmpty()) {
            redirectAttributes.addFlashAttribute("flashError",
                    messageSource.getMessage("reconcile.rules.fromJournal.notFound", null,
                            LocaleContextHolder.getLocale()));
            return "redirect:/journals";
        }

        GeneralJournal journal = source.get();
        List<JournalEntry> bankEntries = journal.getEntries().stream()
                .filter(entry -> entry.getAccount() != null
                        && entry.getAccount().getCategory() == AccountCategory.BANK)
                .toList();
        if (journal.getStatus() != JournalStatus.POSTED || bankEntries.size() != 1) {
            redirectAttributes.addFlashAttribute("flashError",
                    messageSource.getMessage("reconcile.rules.fromJournal.ineligible", null,
                            LocaleContextHolder.getLocale()));
            return "redirect:/journals/" + journalId;
        }

        JournalEntry bankEntry = bankEntries.getFirst();
        String matchText = firstNonBlank(bankEntry.getDescription(), journal.getNarrative(), journal.getReference());
        if (matchText == null) {
            redirectAttributes.addFlashAttribute("flashError",
                    messageSource.getMessage("reconcile.rules.fromJournal.missingText", null,
                            LocaleContextHolder.getLocale()));
            return "redirect:/journals/" + journalId;
        }

        List<ChartOfAccount> counterpartAccounts = new ArrayList<>();
        for (JournalEntry entry : journal.getEntries()) {
            ChartOfAccount account = entry.getAccount();
            if (account != null && account.getCategory() != AccountCategory.BANK
                    && Boolean.TRUE.equals(account.getActive())
                    && counterpartAccounts.stream().noneMatch(candidate -> candidate.getId().equals(account.getId()))) {
                counterpartAccounts.add(account);
            }
        }
        if (counterpartAccounts.isEmpty()) {
            redirectAttributes.addFlashAttribute("flashError",
                    messageSource.getMessage("reconcile.rules.fromJournal.missingTarget", null,
                            LocaleContextHolder.getLocale()));
            return "redirect:/journals/" + journalId;
        }

        populateCategorizationRulesModel(model);
        String ruleName = journal.getJournalNumber() + " - " + matchText;
        model.addAttribute("ruleName", truncate(ruleName, 120));
        model.addAttribute("matchText", truncate(matchText, 255));
        model.addAttribute("targetAccountId",
                counterpartAccounts.size() == 1 ? counterpartAccounts.getFirst().getId() : null);
        model.addAttribute("sourceJournalNumber", journal.getJournalNumber());
        model.addAttribute("sourceCounterpartCount", counterpartAccounts.size());
        model.addAttribute("active", "reconcile");
        return "reconcile_rules";
    }

    @PostMapping("/reconcile/rules")
    public String createCategorizationRule(@RequestParam String name, @RequestParam String matchText,
                                          @RequestParam int priority, @RequestParam Long targetAccountId,
                                          RedirectAttributes redirectAttributes) {
        try {
            reconciliationService.createCategorizationRule(name, matchText, priority, targetAccountId);
            redirectAttributes.addFlashAttribute("flashSuccess", "Categorization rule saved");
        } catch (IllegalArgumentException exception) {
            redirectAttributes.addFlashAttribute("flashError", exception.getMessage());
        }
        return "redirect:/reconcile/rules";
    }

    @PostMapping("/reconcile/rules/{id}/deactivate")
    public String deactivateCategorizationRule(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            reconciliationService.deactivateCategorizationRule(id);
            redirectAttributes.addFlashAttribute("flashSuccess", "Categorization rule disabled");
        } catch (IllegalArgumentException exception) {
            redirectAttributes.addFlashAttribute("flashError", exception.getMessage());
        }
        return "redirect:/reconcile/rules";
    }

    @PostMapping("/reconcile/finish")
    public String finishReconciliation(@RequestParam Long accountId,
                                       @RequestParam String statementDate,
                                       @RequestParam String statementEndingBalance,
                                       @RequestParam(value = "entryIds", required = false) List<Long> entryIds,
                                       RedirectAttributes redirectAttributes) {
        try {
            var session = reconciliationService.reconcile(
                    accountId,
                    parseDate(statementDate),
                    new BigDecimal(statementEndingBalance),
                    entryIds);
            redirectAttributes.addFlashAttribute("flashSuccess", "Bank reconciliation completed");
            return "redirect:/reconcile/sessions/" + session.getId() + "/report.pdf";
        } catch (Exception ex) {
            redirectAttributes.addFlashAttribute("flashError", "Reconciliation failed: " + ex.getMessage());
            return "redirect:/reconcile/account/" + accountId;
        }
    }

    private LocalDate parseDate(String date) {
        try {
            return LocalDate.parse(date);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("Statement date must be YYYY-MM-DD");
        }
    }

    private void populateCategorizationRulesModel(Model model) {
        model.addAttribute("rules", reconciliationService.getCategorizationRules());
        model.addAttribute("accounts", reconciliationService.getCategorizationAccounts());
        model.addAttribute("ruleName", "");
        model.addAttribute("matchText", "");
        model.addAttribute("targetAccountId", null);
        model.addAttribute("sourceJournalNumber", null);
        model.addAttribute("sourceCounterpartCount", 0);
    }

    private String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate.trim();
            }
        }
        return null;
    }

    private String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
