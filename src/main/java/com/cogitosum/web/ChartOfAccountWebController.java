package com.cogitosum.web;

import com.cogitosum.entity.AccountType;
import com.cogitosum.entity.AccountCategory;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.service.AccountingReportService;
import com.cogitosum.service.ChartOfAccountService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Controller
@RequestMapping("/accounts")
public class ChartOfAccountWebController {

    @Autowired
    private ChartOfAccountService chartOfAccountService;

    @Autowired
    private AccountingReportService accountingReportService;

    @GetMapping
    public String list(Model model) {
        List<ChartOfAccount> accounts = chartOfAccountService.getAllAccounts();
        model.addAttribute("accounts", accounts);
        model.addAttribute("accountEndingBalances",
                chartOfAccountService.getBalancesAsOf(accounts, LocalDate.now()));
        model.addAttribute("accountTypes", AccountType.values());
        return "accounts/list";
    }

    @GetMapping("/new")
    public String newForm(Model model) {
        ChartOfAccount a = new ChartOfAccount();
        a.setActive(true);
        a.setCurrency("CAD");
        model.addAttribute("account", a);
        model.addAttribute("bankStatementAccountConfigured", false);
        model.addAttribute("types", AccountType.values());
        model.addAttribute("categories", AccountCategory.values());
        model.addAttribute("accounts", chartOfAccountService.getAllAccounts());
        model.addAttribute("isNew", true);
        return "accounts/form";
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable Long id,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                         Model model, RedirectAttributes ra) {
        if (from != null && to != null && from.isAfter(to)) {
            LocalDate swap = from;
            from = to;
            to = swap;
        }
        LocalDate filterFrom = from;
        LocalDate filterTo = to;
        return chartOfAccountService.getAccountById(id)
                .map(account -> {
                    model.addAttribute("account", account);
                    model.addAttribute("journalEntries",
                            accountingReportService.getAccountTransactions(id, filterFrom, filterTo));
                    BigDecimal openingBalance = account.getOpeningBalance() == null
                            ? BigDecimal.ZERO
                            : account.getOpeningBalance();
                    BigDecimal displayedOpeningBalance = filterFrom == null
                            ? openingBalance
                            : chartOfAccountService.getBalancesAsOf(List.of(account), filterFrom.minusDays(1))
                                    .get(account.getId());
                    BigDecimal endingBalance = chartOfAccountService.getBalancesAsOf(
                                    List.of(account), filterTo == null ? LocalDate.now() : filterTo)
                            .get(account.getId());
                    model.addAttribute("openingBalance", displayedOpeningBalance);
                    model.addAttribute("endingBalance", endingBalance);
                    model.addAttribute("filterFrom", filterFrom);
                    model.addAttribute("filterTo", filterTo);
                    return "accounts/detail";
                })
                .orElseGet(() -> {
                    ra.addFlashAttribute("flashError", "Account not found");
                    return "redirect:/accounts";
                });
    }

    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable Long id, Model model, RedirectAttributes ra) {
        return chartOfAccountService.getAccountById(id)
                .map(a -> {
                    model.addAttribute("account", a);
                    model.addAttribute("bankStatementAccountConfigured",
                            a.getBankStatementAccountIdHash() != null);
                    model.addAttribute("types", AccountType.values());
                    model.addAttribute("categories", AccountCategory.values());
                    model.addAttribute("accounts", chartOfAccountService.getAllAccounts());
                    model.addAttribute("isNew", false);
                    return "accounts/form";
                })
                .orElseGet(() -> {
                    ra.addFlashAttribute("flashError", "Account not found");
                    return "redirect:/accounts";
                });
    }

    @PostMapping
    public String create(@ModelAttribute ChartOfAccount account, RedirectAttributes ra) {
        try {
            chartOfAccountService.createAccount(account);
            ra.addFlashAttribute("flashSuccess", "Account created and added to the General Ledger");
        } catch (Exception e) {
            ra.addFlashAttribute("flashError", "Could not create account: " + e.getMessage());
        }
        return "redirect:/accounts";
    }

    @PostMapping("/{id}")
    public String update(@PathVariable Long id, @ModelAttribute ChartOfAccount account,
                         @RequestParam(defaultValue = "false") boolean clearBankStatementAccountId,
                         RedirectAttributes ra) {
        try {
            chartOfAccountService.updateAccount(id, account, clearBankStatementAccountId);
            ra.addFlashAttribute("flashSuccess", "Account updated");
        } catch (Exception e) {
            ra.addFlashAttribute("flashError", "Could not update account: " + e.getMessage());
        }
        return "redirect:/accounts";
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        try {
            chartOfAccountService.deleteAccount(id);
            ra.addFlashAttribute("flashSuccess", "Account deactivated");
        } catch (Exception e) {
            ra.addFlashAttribute("flashError", "Could not delete account: " + e.getMessage());
        }
        return "redirect:/accounts";
    }
}
