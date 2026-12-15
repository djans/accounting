package com.cogitosum.web;

import com.cogitosum.entity.Invoice;
import com.cogitosum.entity.SalesQuote;
import com.cogitosum.entity.SalesQuoteStatus;
import com.cogitosum.service.CustomerService;
import com.cogitosum.service.InvoiceService;
import com.cogitosum.service.SalesQuoteService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Controller
@RequestMapping("/quotes")
public class SalesQuoteWebController {
    private final SalesQuoteService quoteService;
    private final CustomerService customerService;
    private final InvoiceService invoiceService;

    public SalesQuoteWebController(SalesQuoteService quoteService, CustomerService customerService,
                                   InvoiceService invoiceService) {
        this.quoteService = quoteService;
        this.customerService = customerService;
        this.invoiceService = invoiceService;
    }

    @GetMapping
    public String list(Model model) {
        model.addAttribute("quotes", quoteService.findAll());
        return "quotes/list";
    }

    @GetMapping("/new")
    public String form(Model model) {
        model.addAttribute("customers", customerService.getAllCustomers());
        model.addAttribute("regimes", invoiceService.getRegimes());
        model.addAttribute("suggestedNumber", quoteService.suggestNextNumber());
        model.addAttribute("today", LocalDate.now());
        model.addAttribute("expiry", LocalDate.now().plusDays(30));
        return "quotes/form";
    }

    @PostMapping
    public String create(@RequestParam Long customerId, @RequestParam(required = false) String quoteNumber,
                         @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate quoteDate,
                         @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate validUntil,
                         @RequestParam(defaultValue = "30") int paymentTermsDays,
                         @RequestParam(required = false) String taxRegime,
                         @RequestParam(required = false) String notes,
                         @RequestParam(required = false) List<String> descriptions,
                         @RequestParam(required = false) List<BigDecimal> quantities,
                         @RequestParam(required = false) List<BigDecimal> unitPrices,
                         RedirectAttributes redirect) {
        try {
            SalesQuote quote = quoteService.create(customerId, quoteNumber, quoteDate, validUntil,
                    paymentTermsDays, taxRegime, notes, descriptions, quantities, unitPrices);
            redirect.addFlashAttribute("flashSuccess", "Quote " + quote.getQuoteNumber() + " created");
            return "redirect:/quotes/" + quote.getId();
        } catch (RuntimeException exception) {
            redirect.addFlashAttribute("flashError", "Could not create quote: " + exception.getMessage());
            return "redirect:/quotes/new";
        }
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        model.addAttribute("quote", quoteService.get(id));
        return "quotes/detail";
    }

    @PostMapping("/{id}/send")
    public String send(@PathVariable Long id, RedirectAttributes redirect) {
        return transition(id, redirect, () -> quoteService.markSent(id));
    }

    @PostMapping("/{id}/accept")
    public String accept(@PathVariable Long id, RedirectAttributes redirect) {
        return transition(id, redirect, () -> quoteService.accept(id));
    }

    @PostMapping("/{id}/reject")
    public String reject(@PathVariable Long id, RedirectAttributes redirect) {
        return transition(id, redirect, () -> quoteService.close(id, SalesQuoteStatus.REJECTED));
    }

    @PostMapping("/{id}/cancel")
    public String cancel(@PathVariable Long id, RedirectAttributes redirect) {
        return transition(id, redirect, () -> quoteService.close(id, SalesQuoteStatus.CANCELLED));
    }

    @PostMapping("/{id}/convert")
    public String convert(@PathVariable Long id, RedirectAttributes redirect) {
        try {
            Invoice invoice = quoteService.convertToInvoice(id);
            redirect.addFlashAttribute("flashSuccess", "Quote converted to invoice " + invoice.getInvoiceNumber());
            return "redirect:/invoices/" + invoice.getId();
        } catch (RuntimeException exception) {
            redirect.addFlashAttribute("flashError", "Could not convert quote: " + exception.getMessage());
            return "redirect:/quotes/" + id;
        }
    }

    private String transition(Long id, RedirectAttributes redirect, Runnable operation) {
        try {
            operation.run();
            redirect.addFlashAttribute("flashSuccess", "Quote status updated");
        } catch (RuntimeException exception) {
            redirect.addFlashAttribute("flashError", "Could not update quote: " + exception.getMessage());
        }
        return "redirect:/quotes/" + id;
    }
}
