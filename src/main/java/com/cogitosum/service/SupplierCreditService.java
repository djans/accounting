package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
public class SupplierCreditService {
    private static final String AP_ACCOUNT = BillPostingService.AP_ACCOUNT;
    private static final String DEFAULT_EXPENSE = BillPostingService.DEFAULT_EXPENSE;
    private final SupplierCreditNoteRepository noteRepository;
    private final SupplierCreditAllocationRepository allocationRepository;
    private final SupplierCreditRefundRepository refundRepository;
    private final BillRepository billRepository;
    private final ChartOfAccountRepository accountRepository;
    private final GeneralJournalService journalService;
    private final CurrentCompanyContext companyContext;

    public SupplierCreditService(SupplierCreditNoteRepository noteRepository,
                                 SupplierCreditAllocationRepository allocationRepository,
                                 SupplierCreditRefundRepository refundRepository,
                                 BillRepository billRepository,
                                 ChartOfAccountRepository accountRepository,
                                 GeneralJournalService journalService,
                                 CurrentCompanyContext companyContext) {
        this.noteRepository = noteRepository;
        this.allocationRepository = allocationRepository;
        this.refundRepository = refundRepository;
        this.billRepository = billRepository;
        this.accountRepository = accountRepository;
        this.journalService = journalService;
        this.companyContext = companyContext;
    }

    @Transactional
    public SupplierCreditNote issue(CreateRequest request) {
        Long companyId = companyContext.requireCompanyId();
        validateText(request.creditNumber(), "Supplier credit number", 100);
        validateText(request.reason(), "Reason", 1000);
        if (noteRepository.existsByCompanyIdAndCreditNumber(companyId, request.creditNumber().trim())) {
            throw new IllegalArgumentException("Supplier credit number already exists");
        }
        LocalDate creditDate = Objects.requireNonNull(request.creditDate(), "Credit date is required");
        Bill bill = billRepository.findLockedByIdAndCompanyId(request.sourceBillId(), companyId)
                .orElseThrow(() -> new IllegalArgumentException("Source bill not found"));
        if (bill.getStatus() == BillStatus.DRAFT || bill.getStatus() == BillStatus.CANCELLED) {
            throw new IllegalStateException("Supplier credits require an active received bill");
        }
        if (creditDate.isBefore(bill.getBillDate())) {
            throw new IllegalArgumentException("Credit date cannot precede the source bill date");
        }
        if (request.lines() == null || request.lines().isEmpty()) {
            throw new IllegalArgumentException("At least one source-linked credit line is required");
        }

        SupplierCreditNote note = new SupplierCreditNote();
        note.setCompany(companyContext.requireCompany());
        note.setSourceBill(bill);
        note.setCreditNumber(request.creditNumber().trim());
        note.setCreditDate(creditDate);
        note.setReason(request.reason().trim());
        note.setStatus(SupplierCreditStatus.DRAFT);

        List<SupplierCreditNote> existingNotes =
                noteRepository.findByCompanyIdAndSourceBillIdAndStatus(
                        companyId, bill.getId(), SupplierCreditStatus.ISSUED);
        BigDecimal subtotal = BigDecimal.ZERO;
        int lineNumber = 1;
        for (CreditLineRequest lineRequest : request.lines()) {
            validateText(lineRequest.description(), "Line description", 500);
            requireMoney(lineRequest.netAmount(), "Credit line amount");
            BillLineItem sourceLine = bill.getLineItems().stream()
                    .filter(item -> Objects.equals(item.getId(), lineRequest.sourceBillLineId()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Each supplier credit line must reference a line on the source bill"));
            BigDecimal previouslyCredited = existingNotes.stream()
                    .flatMap(existing -> existing.getLines().stream())
                    .filter(existing -> Objects.equals(existing.getSourceBillLine().getId(), sourceLine.getId()))
                    .map(SupplierCreditLine::getNetAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal remainingLine = sourceLine.calculateTotal().subtract(previouslyCredited);
            if (lineRequest.netAmount().compareTo(remainingLine) > 0) {
                throw new IllegalArgumentException("Credit line exceeds the remaining amount on its source bill line");
            }
            SupplierCreditLine line = new SupplierCreditLine();
            line.setCreditNote(note);
            line.setSourceBillLine(sourceLine);
            line.setLineNumber(lineNumber++);
            line.setDescription(lineRequest.description().trim());
            line.setNetAmount(lineRequest.netAmount().setScale(2, RoundingMode.HALF_UP));
            note.getLines().add(line);
            subtotal = subtotal.add(line.getNetAmount());
        }

        BigDecimal sourceSubtotal = zero(bill.getSubtotal());
        if (sourceSubtotal.signum() <= 0) {
            throw new IllegalStateException("Source bill subtotal must be positive");
        }
        List<SupplierCreditTaxLine> taxSnapshots = new ArrayList<>();
        BigDecimal taxTotal = BigDecimal.ZERO;
        for (TaxDocumentLine original : bill.getTaxLines()) {
            BigDecimal amount = prorate(zero(original.getTaxAmount()), subtotal, sourceSubtotal);
            SupplierCreditTaxLine snapshot = new SupplierCreditTaxLine();
            snapshot.setCreditNote(note);
            snapshot.setTaxItem(original.getTaxItem());
            snapshot.setTaxItemCode(original.getTaxItemCode());
            snapshot.setTaxItemName(original.getTaxItemName());
            snapshot.setTaxRate(original.getTaxRate());
            snapshot.setAgencyCode(original.getAgencyCode());
            snapshot.setAgencyName(original.getAgencyName());
            snapshot.setPayableAccountNumber(original.getPayableAccountNumber());
            snapshot.setItcAccountNumber(original.getItcAccountNumber());
            snapshot.setPurchaseReturnLine(original.getPurchaseReturnLine());
            snapshot.setTaxableBase(prorate(zero(original.getTaxableBase()), subtotal, sourceSubtotal));
            snapshot.setTaxAmount(amount);
            taxSnapshots.add(snapshot);
            taxTotal = taxTotal.add(amount);
        }
        if (bill.getTaxLines().isEmpty()) {
            taxTotal = addLegacyTaxSnapshot(note, taxSnapshots, bill.getGstAmount(), subtotal,
                    sourceSubtotal, "GST", "GST", "Canada Revenue Agency", "1300", taxTotal);
            taxTotal = addLegacyTaxSnapshot(note, taxSnapshots, bill.getHstAmount(), subtotal,
                    sourceSubtotal, "HST", "HST", "Canada Revenue Agency", "1320", taxTotal);
            taxTotal = addLegacyTaxSnapshot(note, taxSnapshots, bill.getQstAmount(), subtotal,
                    sourceSubtotal, "QST", "QST", "Revenu Québec", "1310", taxTotal);
        }
        note.setTaxLines(taxSnapshots);
        note.setSubtotal(subtotal);
        note.setTotalTax(taxTotal);
        note.setTotalAmount(subtotal.add(taxTotal));

        BigDecimal previouslyCreditedTotal = existingNotes.stream()
                .map(SupplierCreditNote::getTotalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (note.getTotalAmount().compareTo(zero(bill.getTotalAmount()).subtract(previouslyCreditedTotal)) > 0) {
            throw new IllegalArgumentException("Supplier credit exceeds the uncredited source bill balance");
        }
        note = noteRepository.save(note);
        bill.setCreditedAmount(zero(bill.getCreditedAmount()).add(note.getTotalAmount()));
        updateBillStatus(bill);
        postCredit(note);
        note.setIssuedAt(LocalDateTime.now());
        note.setStatus(SupplierCreditStatus.ISSUED);
        return noteRepository.save(note);
    }

    @Transactional
    public SupplierCreditAllocation allocate(Long creditNoteId, Long targetBillId,
                                             BigDecimal amount, LocalDate allocationDate) {
        Long companyId = companyContext.requireCompanyId();
        SupplierCreditNote note = noteRepository.findLockedByIdAndCompanyId(creditNoteId, companyId)
                .orElseThrow(() -> new IllegalArgumentException("Supplier credit not found"));
        if (note.getStatus() != SupplierCreditStatus.ISSUED) {
            throw new IllegalStateException("Only issued supplier credits can be allocated");
        }
        requireMoney(amount, "Allocation amount");
        if (allocationDate == null || allocationDate.isBefore(note.getCreditDate())) {
            throw new IllegalArgumentException("Allocation date cannot precede the credit date");
        }
        Bill target = billRepository.findLockedByIdAndCompanyId(targetBillId, companyId)
                .orElseThrow(() -> new IllegalArgumentException("Target bill not found"));
        if (target.getStatus() == BillStatus.DRAFT || target.getStatus() == BillStatus.CANCELLED
                || !Objects.equals(target.getVendor().getId(), note.getSourceBill().getVendor().getId())) {
            throw new IllegalArgumentException("Credit can only be allocated to an active bill for the same vendor");
        }
        BigDecimal availableCredit = remainingCredit(note, companyId);
        if (amount.compareTo(availableCredit) > 0) {
            throw new IllegalArgumentException("Allocation exceeds the supplier credit's remaining amount");
        }
        Bill source = target;
        if (!Objects.equals(target.getId(), note.getSourceBill().getId())) {
            source = billRepository.findLockedByIdAndCompanyId(note.getSourceBill().getId(), companyId)
                    .orElseThrow(() -> new IllegalArgumentException("Source bill not found"));
            BigDecimal targetBalance = zero(target.getTotalAmount())
                    .subtract(zero(target.getPaidAmount()))
                    .subtract(zero(target.getCreditedAmount()));
            if (amount.compareTo(targetBalance) > 0) {
                throw new IllegalArgumentException("Allocation exceeds the target bill's remaining payable");
            }
        }
        SupplierCreditAllocation allocation = new SupplierCreditAllocation();
        allocation.setCompany(companyContext.requireCompany());
        allocation.setCreditNote(note);
        allocation.setTargetBill(target);
        allocation.setAmount(amount.setScale(2, RoundingMode.HALF_UP));
        allocation.setAllocationDate(allocationDate);
        SupplierCreditAllocation saved = allocationRepository.save(allocation);
        if (!Objects.equals(target.getId(), note.getSourceBill().getId())) {
            source.setCreditedAmount(source.getCreditedAmount().subtract(amount));
            target.setCreditedAmount(target.getCreditedAmount().add(amount));
            updateBillStatus(source);
            updateBillStatus(target);
        }
        return saved;
    }

    @Transactional
    public SupplierCreditRefund refund(Long creditNoteId, BigDecimal amount, LocalDate refundDate,
                                       Long bankAccountId, String reference, String reason) {
        Long companyId = companyContext.requireCompanyId();
        SupplierCreditNote note = noteRepository.findLockedByIdAndCompanyId(creditNoteId, companyId)
                .orElseThrow(() -> new IllegalArgumentException("Supplier credit not found"));
        if (note.getStatus() != SupplierCreditStatus.ISSUED) {
            throw new IllegalStateException("Only issued supplier credits can be refunded");
        }
        requireMoney(amount, "Refund amount");
        if (refundDate == null || refundDate.isBefore(note.getCreditDate())) {
            throw new IllegalArgumentException("Refund date cannot precede the credit date");
        }
        validateText(reason, "Refund reason", 1000);
        String normalizedReference = reference == null || reference.isBlank() ? null : reference.trim();
        if (normalizedReference != null && normalizedReference.length() > 255) {
            throw new IllegalArgumentException("Refund reference cannot exceed 255 characters");
        }
        if (normalizedReference != null
                && refundRepository.existsByCompanyIdAndReference(companyId, normalizedReference)) {
            throw new IllegalArgumentException("Refund reference already exists");
        }
        ChartOfAccount bank = accountRepository.findByIdAndCompanyId(bankAccountId, companyId)
                .orElseThrow(() -> new IllegalArgumentException("Bank account not found"));
        if (bank.getCategory() != AccountCategory.BANK || !Boolean.TRUE.equals(bank.getActive())) {
            throw new IllegalArgumentException("Select an active bank account");
        }
        if (amount.compareTo(remainingCredit(note, companyId)) > 0) {
            throw new IllegalArgumentException("Refund exceeds the supplier credit's unallocated balance");
        }
        SupplierCreditRefund refund = new SupplierCreditRefund();
        refund.setCompany(companyContext.requireCompany());
        refund.setCreditNote(note);
        refund.setBankAccount(bank);
        refund.setAmount(amount.setScale(2, RoundingMode.HALF_UP));
        refund.setRefundDate(refundDate);
        refund.setReference(normalizedReference);
        refund.setReason(reason.trim());
        refund = refundRepository.save(refund);
        postRefund(refund);
        Bill source = billRepository.findLockedByIdAndCompanyId(note.getSourceBill().getId(), companyId)
                .orElseThrow(() -> new IllegalArgumentException("Source bill not found"));
        source.setCreditedAmount(source.getCreditedAmount().subtract(amount));
        updateBillStatus(source);
        return refundRepository.save(refund);
    }

    @Transactional(readOnly = true)
    public List<SupplierCreditNote> list() {
        return noteRepository.findAllByCompanyIdOrderByCreditDateDescIdDesc(companyContext.requireCompanyId());
    }

    @Transactional(readOnly = true)
    public Optional<SupplierCreditNote> getById(Long id) {
        return noteRepository.findByIdAndCompanyId(id, companyContext.requireCompanyId());
    }

    @Transactional(readOnly = true)
    public BigDecimal remainingCredit(Long creditNoteId) {
        Long companyId = companyContext.requireCompanyId();
        SupplierCreditNote note = noteRepository.findByIdAndCompanyId(creditNoteId, companyId)
                .orElseThrow(() -> new IllegalArgumentException("Supplier credit not found"));
        return remainingCredit(note, companyId);
    }

    private BigDecimal remainingCredit(SupplierCreditNote note, Long companyId) {
        return note.getTotalAmount()
                .subtract(zero(allocationRepository.sumForCredit(companyId, note.getId())))
                .subtract(zero(refundRepository.sumForCredit(companyId, note.getId())));
    }

    private void postCredit(SupplierCreditNote note) {
        GeneralJournal journal = new GeneralJournal();
        journal.setJournalDate(note.getCreditDate());
        journal.setNarrative("Supplier credit " + note.getCreditNumber()
                + " for bill " + note.getSourceBill().getBillNumber());
        journal.setReference("SUPPLIER-CREDIT-" + note.getId());
        List<JournalEntry> entries = new ArrayList<>();
        int lineNo = 1;
        entries.add(entry(account(AP_ACCOUNT), note.getTotalAmount(), BigDecimal.ZERO,
                "Accounts payable credit " + note.getCreditNumber(), lineNo++));
        BigDecimal subtotal = zero(note.getSubtotal());
        ChartOfAccount fallback = note.getLines().stream()
                .anyMatch(line -> line.getSourceBillLine().getExpenseAccount() == null)
                ? account(DEFAULT_EXPENSE) : null;
        for (SupplierCreditLine line : note.getLines()) {
            ChartOfAccount expense = line.getSourceBillLine().getExpenseAccount() == null
                    ? fallback : line.getSourceBillLine().getExpenseAccount();
            entries.add(entry(expense, BigDecimal.ZERO, line.getNetAmount(),
                    "Supplier return: " + line.getDescription(), lineNo++));
        }

        for (SupplierCreditTaxLine tax : note.getTaxLines()) {
            if (tax.getTaxAmount().signum() == 0) continue;
            if (tax.getItcAccountNumber() != null && !tax.getItcAccountNumber().isBlank()) {
                JournalEntry taxEntry = entry(account(tax.getItcAccountNumber()), BigDecimal.ZERO,
                        tax.getTaxAmount(), "Reverse purchase tax " + tax.getTaxItemCode(), lineNo++);
                if (tax.getTaxItem() != null) {
                    taxEntry.setTaxAgency(tax.getTaxItem().getAgency());
                    taxEntry.setTaxItem(tax.getTaxItem());
                }
                entries.add(taxEntry);
            } else {
                BigDecimal remaining = tax.getTaxAmount();
                for (int i = 0; i < note.getLines().size(); i++) {
                    SupplierCreditLine creditLine = note.getLines().get(i);
                    BigDecimal share = i == note.getLines().size() - 1 ? remaining
                            : tax.getTaxAmount().multiply(creditLine.getNetAmount())
                                    .divide(subtotal, 2, RoundingMode.HALF_UP);
                    remaining = remaining.subtract(share);
                    if (share.signum() == 0) continue;
                    ChartOfAccount expense = creditLine.getSourceBillLine().getExpenseAccount() == null
                            ? fallback : creditLine.getSourceBillLine().getExpenseAccount();
                    entries.add(entry(expense, BigDecimal.ZERO, share,
                            "Reverse non-recoverable purchase tax " + tax.getTaxItemCode(), lineNo++));
                }
            }
        }
        journal.setEntries(entries);
        GeneralJournal saved = journalService.createJournal(journal);
        journalService.postJournal(saved.getId(), "supplier-credit");
        note.setJournalId(saved.getId());
    }

    private void updateBillStatus(Bill bill) {
        BigDecimal outstanding = zero(bill.getTotalAmount())
                .subtract(zero(bill.getPaidAmount()))
                .subtract(zero(bill.getCreditedAmount()));
        if (outstanding.signum() <= 0) {
            bill.setStatus(BillStatus.PAID);
        } else if (zero(bill.getPaidAmount()).add(zero(bill.getCreditedAmount())).signum() > 0) {
            bill.setStatus(BillStatus.PARTIALLY_PAID);
        } else {
            bill.setStatus(BillStatus.RECEIVED);
        }
    }

    private void postRefund(SupplierCreditRefund refund) {
        GeneralJournal journal = new GeneralJournal();
        journal.setJournalDate(refund.getRefundDate());
        journal.setNarrative("Supplier refund for credit " + refund.getCreditNote().getCreditNumber());
        journal.setReference("SUPPLIER-CREDIT-REFUND-" + refund.getId());
        journal.setEntries(List.of(
                entry(refund.getBankAccount(), refund.getAmount(), BigDecimal.ZERO,
                        "Supplier refund " + refund.getCreditNote().getCreditNumber(), 1),
                entry(account(AP_ACCOUNT), BigDecimal.ZERO, refund.getAmount(),
                        "Settle supplier credit " + refund.getCreditNote().getCreditNumber(), 2)));
        GeneralJournal saved = journalService.createJournal(journal);
        journalService.postJournal(saved.getId(), "supplier-credit-refund");
        refund.setJournalId(saved.getId());
    }

    private ChartOfAccount account(String number) {
        return accountRepository.findByCompanyIdAndAccountNumber(companyContext.requireCompanyId(), number)
                .orElseThrow(() -> new IllegalStateException("Required account not seeded: " + number));
    }

    private JournalEntry entry(ChartOfAccount account, BigDecimal debit, BigDecimal credit,
                               String description, int line) {
        JournalEntry entry = new JournalEntry();
        entry.setAccount(account);
        entry.setDebit(debit);
        entry.setCredit(credit);
        entry.setDescription(description);
        entry.setLineNumber(line);
        return entry;
    }

    private BigDecimal prorate(BigDecimal amount, BigDecimal creditSubtotal, BigDecimal sourceSubtotal) {
        return amount.multiply(creditSubtotal).divide(sourceSubtotal, 2, RoundingMode.HALF_UP);
    }

    private BigDecimal addLegacyTaxSnapshot(SupplierCreditNote note, List<SupplierCreditTaxLine> snapshots,
                                            BigDecimal sourceAmount, BigDecimal creditSubtotal,
                                            BigDecimal sourceSubtotal, String code, String name,
                                            String agency, String itcAccount, BigDecimal currentTotal) {
        BigDecimal amount = prorate(zero(sourceAmount), creditSubtotal, sourceSubtotal);
        if (amount.signum() == 0) return currentTotal;
        SupplierCreditTaxLine snapshot = new SupplierCreditTaxLine();
        snapshot.setCreditNote(note);
        snapshot.setTaxItemCode(code);
        snapshot.setTaxItemName(name);
        snapshot.setTaxRate(BigDecimal.ZERO);
        snapshot.setAgencyCode(code);
        snapshot.setAgencyName(agency);
        snapshot.setItcAccountNumber(itcAccount);
        snapshot.setTaxableBase(creditSubtotal);
        snapshot.setTaxAmount(amount);
        snapshots.add(snapshot);
        return currentTotal.add(amount);
    }

    private BigDecimal zero(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }

    private void requireMoney(BigDecimal amount, String label) {
        if (amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException(label + " must be positive and use at most two decimals");
        }
    }

    private void validateText(String value, String label, int maxLength) {
        if (value == null || value.isBlank() || value.trim().length() > maxLength) {
            throw new IllegalArgumentException(label + " is required and cannot exceed " + maxLength + " characters");
        }
    }

    public record CreateRequest(Long sourceBillId, String creditNumber, LocalDate creditDate,
                                String reason, List<CreditLineRequest> lines) { }
    public record CreditLineRequest(Long sourceBillLineId, String description, BigDecimal netAmount) { }
}
