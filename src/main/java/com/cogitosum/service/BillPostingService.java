package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.BillRepository;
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
 * Posts a journal entry when a bill is received:
 *   Dr Expense/Asset account (per line), Dr TPS ITC, Dr TVQ ITC, Dr HST ITC, Cr Accounts Payable.
 * On update, reverses the prior posting and creates a fresh one.
 * On cancel, reverses without re-posting. Mirrors {@link InvoicePostingService}.
 */
@Service
public class BillPostingService {

    public static final String AP_ACCOUNT = "2000";       // Comptes fournisseurs
    public static final String TPS_ITC = "1300";          // TPS à recevoir (CTI)
    public static final String TVQ_ITC = "1310";          // TVQ à recevoir (RTI)
    public static final String HST_ITC = "1320";          // HST à recevoir (CTI)
    public static final String DEFAULT_EXPENSE = "5000";   // Coût des marchandises vendues — repli

    @Autowired
    private GeneralJournalService journalService;

    @Autowired
    private GeneralJournalRepository journalRepository;

    @Autowired
    private BillRepository billRepository;

    @Autowired
    private ChartOfAccountRepository accountRepository;

    @Autowired
    private CurrentCompanyContext companyContext;

    @Transactional
    public void postBill(Bill bill) {
        if (bill.getStatus() == BillStatus.DRAFT || bill.getStatus() == BillStatus.CANCELLED) return;

        Long companyId = companyContext.requireCompanyId();
        Bill currentBill = bill.getId() == null ? bill : billRepository
                .findLockedByIdAndCompanyId(bill.getId(), companyId)
                .orElseThrow(() -> new IllegalArgumentException("Bill not found"));
        if (currentBill.getStatus() == BillStatus.DRAFT || currentBill.getStatus() == BillStatus.CANCELLED) return;
        Optional<GeneralJournal> existing = journalRepository.findByCompanyIdAndReference(
                companyId, "BILL-" + currentBill.getId());
        if (existing.isPresent() && existing.get().getStatus() == JournalStatus.POSTED) {
            return;
        }

        GeneralJournal jl = buildBillJournal(currentBill);
        if (jl == null) return;
        GeneralJournal saved = journalService.createJournal(jl);
        journalService.postJournal(saved.getId(), "auto-bill");
    }

    @Transactional
    public void repostBill(Bill bill) {
        reversePriorPosting(bill, "Bill updated");
        postBill(bill);
    }

    @Transactional
    public void reverseBill(Bill bill, String reason) {
        reversePriorPosting(bill, reason);
    }

    private void reversePriorPosting(Bill bill, String reason) {
        Optional<GeneralJournal> existing = journalRepository.findAllByCompanyId(companyContext.requireCompanyId()).stream()
            .filter(j -> ("BILL-" + bill.getId()).equals(j.getReference()))
            .filter(j -> j.getStatus() == JournalStatus.POSTED)
            .findFirst();
        existing.ifPresent(j -> journalService.reverseJournal(j.getId(), reason));
    }

    private GeneralJournal buildBillJournal(Bill bill) {
        BigDecimal total = bill.getTotalAmount();
        if (total == null || total.compareTo(BigDecimal.ZERO) == 0) return null;

        ChartOfAccount ap = lookup(AP_ACCOUNT);

        GeneralJournal jl = new GeneralJournal();
        jl.setJournalDate(bill.getBillDate() == null ? LocalDate.now() : bill.getBillDate());
        jl.setNarrative("Bill " + bill.getBillNumber()
            + (bill.getVendor() != null ? " - " + bill.getVendor().getBusinessName() : ""));
        jl.setReference("BILL-" + bill.getId());

        List<JournalEntry> entries = new ArrayList<>();
        int line = 1;

        // Dr each line to its expense/asset account (fallback to a default expense account).
        ChartOfAccount fallback = bill.getLineItems().stream()
                .anyMatch(item -> item.getExpenseAccount() == null)
                ? lookup(DEFAULT_EXPENSE) : null;
        for (BillLineItem item : bill.getLineItems()) {
            ChartOfAccount expense = item.getExpenseAccount() != null ? item.getExpenseAccount() : fallback;
            entries.add(entry(expense, item.calculateTotal(), BigDecimal.ZERO, item.getDescription(), line++));
        }

        if (bill.getTaxLines() != null && !bill.getTaxLines().isEmpty()) {
            for (TaxDocumentLine taxLine : bill.getTaxLines()) {
                if (taxLine.getTaxAmount().signum() == 0) continue;
                if (taxLine.getItcAccountNumber() != null && !taxLine.getItcAccountNumber().isBlank()) {
                    JournalEntry taxEntry = entry(lookup(taxLine.getItcAccountNumber()),
                            taxLine.getTaxAmount(), BigDecimal.ZERO,
                            "Purchase tax " + taxLine.getTaxItemCode(), line++);
                    if (taxLine.getTaxItem() != null) {
                        taxEntry.setTaxAgency(taxLine.getTaxItem().getAgency());
                        taxEntry.setTaxItem(taxLine.getTaxItem());
                    }
                    entries.add(taxEntry);
                } else {
                    line = addNonRecoverableTax(entries, bill, fallback, taxLine, line);
                }
            }
        } else {
            BigDecimal gst = bill.getGstAmount() == null ? BigDecimal.ZERO : bill.getGstAmount();
            if (gst.compareTo(BigDecimal.ZERO) > 0) {
                entries.add(entry(lookup(TPS_ITC), gst, BigDecimal.ZERO, "TPS/GST payée (CTI)", line++));
            }
            BigDecimal qst = bill.getQstAmount() == null ? BigDecimal.ZERO : bill.getQstAmount();
            if (qst.compareTo(BigDecimal.ZERO) > 0) {
                entries.add(entry(lookup(TVQ_ITC), qst, BigDecimal.ZERO, "TVQ/QST payée (RTI)", line++));
            }
            BigDecimal hst = bill.getHstAmount() == null ? BigDecimal.ZERO : bill.getHstAmount();
            if (hst.compareTo(BigDecimal.ZERO) > 0) {
                entries.add(entry(lookup(HST_ITC), hst, BigDecimal.ZERO, "HST payée (CTI)", line++));
            }
        }

        entries.add(entry(ap, BigDecimal.ZERO, total, "A/P for bill " + bill.getBillNumber(), line++));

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

    private int addNonRecoverableTax(List<JournalEntry> entries, Bill bill, ChartOfAccount fallback,
                                     TaxDocumentLine taxLine, int lineNumber) {
        BigDecimal subtotal = bill.getSubtotal();
        if (subtotal == null || subtotal.signum() <= 0) {
            throw new IllegalStateException("Cannot allocate non-recoverable tax without a bill subtotal");
        }
        BigDecimal remaining = taxLine.getTaxAmount();
        List<BillLineItem> items = bill.getLineItems();
        for (int index = 0; index < items.size(); index++) {
            BillLineItem item = items.get(index);
            BigDecimal allocation = index == items.size() - 1
                    ? remaining
                    : taxLine.getTaxAmount().multiply(item.calculateTotal())
                            .divide(subtotal, 2, java.math.RoundingMode.HALF_UP);
            remaining = remaining.subtract(allocation);
            if (allocation.signum() == 0) continue;
            ChartOfAccount expense = item.getExpenseAccount() == null ? fallback : item.getExpenseAccount();
            entries.add(entry(expense, allocation, BigDecimal.ZERO,
                    "Non-recoverable purchase tax " + taxLine.getTaxItemCode(), lineNumber++));
        }
        return lineNumber;
    }
}
