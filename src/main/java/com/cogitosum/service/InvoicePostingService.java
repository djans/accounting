package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Auto-creates and posts a journal entry whenever an invoice is created or updated:
 *   Dr A/R, Cr Sales Revenue, Cr TPS Payable, Cr TVQ Payable, Cr HST Payable.
 * On update, reverses the prior posting and creates a fresh one.
 * On cancel, reverses without re-posting.
 */
@Service
public class InvoicePostingService {

    public static final String AR_ACCOUNT = "1100";
    public static final String SALES_ACCOUNT = "4000";
    public static final String TPS_PAYABLE = "2310";
    public static final String TVQ_PAYABLE = "2320";
    public static final String HST_PAYABLE = "2330";

    @Autowired
    private GeneralJournalService journalService;

    @Autowired
    private GeneralJournalRepository journalRepository;

    @Autowired
    private ChartOfAccountRepository accountRepository;

    @Autowired
    private CurrentCompanyContext companyContext;

    @Transactional
    public void postInvoice(Invoice invoice) {
        if (invoice.getStatus() == InvoiceStatus.CANCELLED) return;
        if (invoice.getId() != null && hasPostedJournal(invoice)) return;

        GeneralJournal jl = buildInvoiceJournal(invoice);
        if (jl == null) return;
        GeneralJournal saved = journalService.createJournal(jl);
        journalService.postJournal(saved.getId(), "auto-invoice");
    }

    @Transactional
    public void repostInvoice(Invoice invoice) {
        reversePriorPosting(invoice, "Invoice updated");
        postInvoice(invoice);
    }

    @Transactional
    public void reverseInvoice(Invoice invoice, String reason) {
        reversePriorPosting(invoice, reason);
    }

    public boolean hasPostedJournal(Invoice invoice) {
        return journalRepository.findAllByCompanyId(companyContext.requireCompanyId()).stream()
            .anyMatch(j -> ("INVOICE-" + invoice.getId()).equals(j.getReference())
                && j.getStatus() == JournalStatus.POSTED);
    }

    private void reversePriorPosting(Invoice invoice, String reason) {
        Optional<GeneralJournal> existing = journalRepository.findAllByCompanyId(companyContext.requireCompanyId()).stream()
            .filter(j -> ("INVOICE-" + invoice.getId()).equals(j.getReference()))
            .filter(j -> j.getStatus() == JournalStatus.POSTED)
            .findFirst();
        existing.ifPresent(j -> journalService.reverseJournal(j.getId(), reason));
    }

    private GeneralJournal buildInvoiceJournal(Invoice invoice) {
        BigDecimal total = invoice.getTotalAmount();
        if (total == null || total.compareTo(BigDecimal.ZERO) == 0) return null;

        ChartOfAccount ar = lookup(AR_ACCOUNT);
        ChartOfAccount sales = lookup(SALES_ACCOUNT);

        GeneralJournal jl = new GeneralJournal();
        jl.setJournalDate(invoice.getInvoiceDate() == null ? LocalDate.now() : invoice.getInvoiceDate());
        jl.setNarrative("Invoice " + invoice.getInvoiceNumber()
            + (invoice.getCustomer() != null ? " - " + invoice.getCustomer().getBusinessName() : ""));
        jl.setReference("INVOICE-" + invoice.getId());

        List<JournalEntry> entries = new ArrayList<>();
        int line = 1;

        entries.add(entry(ar, total, BigDecimal.ZERO, "A/R for invoice " + invoice.getInvoiceNumber(), line++));
        entries.add(entry(sales, BigDecimal.ZERO, invoice.getSubtotal(), "Sales revenue", line++));

        if (invoice.getTaxLines() != null && !invoice.getTaxLines().isEmpty()) {
            for (TaxDocumentLine taxLine : invoice.getTaxLines()) {
                if (taxLine.getTaxAmount().signum() == 0) continue;
                String accountNumber = taxLine.getPayableAccountNumber();
                if (accountNumber == null || accountNumber.isBlank()) {
                    accountNumber = legacyPayableAccount(taxLine.getTaxItemCode());
                }
                JournalEntry taxEntry = entry(lookup(accountNumber), BigDecimal.ZERO, taxLine.getTaxAmount(),
                        "Sales tax " + taxLine.getTaxItemCode(), line++);
                taxEntry.setTaxAgency(taxLine.getTaxItem().getAgency());
                taxEntry.setTaxItem(taxLine.getTaxItem());
                entries.add(taxEntry);
            }
        } else {
            BigDecimal gst = invoice.getGstAmount() == null ? BigDecimal.ZERO : invoice.getGstAmount();
            if (gst.compareTo(BigDecimal.ZERO) > 0) {
                entries.add(entry(lookup(TPS_PAYABLE), BigDecimal.ZERO, gst, "TPS/GST collected", line++));
            }
            BigDecimal qst = invoice.getQstAmount() == null ? BigDecimal.ZERO : invoice.getQstAmount();
            if (qst.compareTo(BigDecimal.ZERO) > 0) {
                entries.add(entry(lookup(TVQ_PAYABLE), BigDecimal.ZERO, qst, "TVQ/QST collected", line++));
            }
            BigDecimal hst = invoice.getHstAmount() == null ? BigDecimal.ZERO : invoice.getHstAmount();
            if (hst.compareTo(BigDecimal.ZERO) > 0) {
                entries.add(entry(lookup(HST_PAYABLE), BigDecimal.ZERO, hst, "HST collected", line++));
            }
        }

        jl.setEntries(entries);
        return jl;
    }

    private JournalEntry entry(ChartOfAccount acct, BigDecimal debit, BigDecimal credit, String desc, int line) {
        JournalEntry e = new JournalEntry();
        e.setAccount(acct);
        e.setDebit(debit);
        e.setCredit(credit);
        e.setDescription(desc);
        e.setLineNumber(line);
        return e;
    }

    private ChartOfAccount lookup(String accountNumber) {
        return accountRepository.findByCompanyIdAndAccountNumber(companyContext.requireCompanyId(), accountNumber)
            .orElseThrow(() -> new IllegalStateException("Required account not seeded: " + accountNumber));
    }

    private String legacyPayableAccount(String taxItemCode) {
        return switch (TaxCalculationService.component(taxItemCode)) {
            case "GST" -> TPS_PAYABLE;
            case "HST" -> HST_PAYABLE;
            case "QST" -> TVQ_PAYABLE;
            default -> throw new IllegalStateException(
                    "Tax item " + taxItemCode + " must have a configured payable account");
        };
    }
}
