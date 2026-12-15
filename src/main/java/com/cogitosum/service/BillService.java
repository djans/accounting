package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.BillRepository;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.VendorRepository;
import com.cogitosum.repository.CreditCardChargeRepository;
import com.cogitosum.repository.WrittenChequeRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Gère les factures d'achat (dépenses fournisseurs) — symétrique de {@link InvoiceService}.
 * Réutilise {@link InvoiceService#resolveRegime} pour appliquer les mêmes taux de taxe.
 */
@Service
public class BillService {

    @Autowired
    private BillRepository billRepository;

    @Autowired
    private BillPostingService billPostingService;

    @Autowired
    private InvoiceService invoiceService;

    @Autowired
    private TaxCodeService taxCodeService;

    @Autowired
    private TaxCalculationService taxCalculationService;

    @Autowired
    private VendorRepository vendorRepository;

    @Autowired
    private ChartOfAccountRepository accountRepository;

    @Autowired
    private CreditCardChargeRepository creditCardChargeRepository;

    @Autowired
    private WrittenChequeRepository writtenChequeRepository;

    @Autowired
    private CurrentCompanyContext companyContext;

    public List<TaxRegime> getRegimes() {
        return taxCodeService.getActiveCodes().isEmpty()
                ? invoiceService.getRegimes()
                : taxCodeService.getActiveCodes().stream()
                        .map(code -> taxCalculationService.toRegime(code, false))
                        .toList();
    }

    @Transactional
    public Bill createBill(Bill bill) {
        return createBill(bill, null);
    }

    @Transactional
    public Bill createBill(Bill bill, String regimeCode) {
        Long companyId = companyContext.requireCompanyId();
        bill.setCompany(companyContext.requireCompany());
        bill.setVendor(vendorRepository.findByIdAndCompanyId(requiredId(bill.getVendor()), companyId)
                .orElseThrow(() -> new IllegalArgumentException("Vendor not found")));
        bill.setVendorDocumentReference(normalizeVendorDocumentReference(bill.getVendorDocumentReference()));
        ensureVendorDocumentReferenceAvailable(bill.getVendor().getId(), bill.getVendorDocumentReference(),
                "bill", bill.getId());
        resolveExpenseAccounts(bill, companyId);
        if (bill.getBillNumber() == null || bill.getBillNumber().isEmpty()) {
            bill.setBillNumber("BILL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        }
        if (bill.getBillDate() == null) {
            bill.setBillDate(LocalDate.now());
        }
        if (bill.getDueDate() == null) {
            bill.setDueDate(LocalDate.now().plusDays(30));
        }
        String effectiveCode = effectiveRegimeCode(bill, regimeCode);
        bill.setTaxRegime(effectiveCode);
        calculateBillTotals(bill, effectiveCode);

        return billRepository.save(bill);
    }

    @Transactional
    public Bill updateBill(Long id, Bill bill) {
        return updateBill(id, bill, null);
    }

    @Transactional
    public Bill updateBill(Long id, Bill bill, String regimeCode) {
        Long companyId = companyContext.requireCompanyId();
        Optional<Bill> existingBill = billRepository.findByIdAndCompanyId(id, companyId);
        if (existingBill.isPresent()) {
            Bill b = existingBill.get();
            if (b.getStatus() != BillStatus.DRAFT) {
                throw new IllegalStateException("Only draft bills can be edited");
            }
            b.setVendor(vendorRepository.findByIdAndCompanyId(requiredId(bill.getVendor()), companyId)
                    .orElseThrow(() -> new IllegalArgumentException("Vendor not found")));
            b.setVendorDocumentReference(normalizeVendorDocumentReference(bill.getVendorDocumentReference()));
            ensureVendorDocumentReferenceAvailable(b.getVendor().getId(), b.getVendorDocumentReference(),
                    "bill", b.getId());
            b.setBillDate(bill.getBillDate());
            b.setDueDate(bill.getDueDate());
            b.setNotes(bill.getNotes());
            resolveExpenseAccounts(bill, companyId);
            b.setLineItems(bill.getLineItems());
            String effectiveCode = effectiveRegimeCode(b, regimeCode);
            b.setTaxRegime(effectiveCode);
            calculateBillTotals(b, effectiveCode);
            Bill saved = billRepository.save(b);
            billPostingService.reverseBill(saved, "Draft bill updated");
            return saved;
        }
        return null;
    }

    public Optional<Bill> getBillById(Long id) {
        return billRepository.findByIdAndCompanyId(id, companyContext.requireCompanyId());
    }

    public Optional<Bill> getBillByBillNumber(String billNumber) {
        return billRepository.findByCompanyIdAndBillNumber(companyContext.requireCompanyId(), billNumber);
    }

    public void ensureVendorDocumentReferenceAvailable(Long vendorId, String reference,
                                                       String documentType, Long excludeId) {
        String normalizedReference = normalizeVendorDocumentReference(reference);
        if (normalizedReference == null) return;
        Long companyId = companyContext.requireCompanyId();
        boolean duplicateBill = billRepository.findAllByCompanyIdOrderByBillNumberDesc(companyId).stream()
                .anyMatch(existing -> !java.util.Objects.equals(existing.getId(), excludeId)
                        && existing.getVendor().getId().equals(vendorId)
                        && existing.getStatus() != BillStatus.CANCELLED
                        && normalizedReference.equals(normalizeVendorDocumentReference(existing.getVendorDocumentReference())));
        boolean duplicateCard = creditCardChargeRepository
                .findAllByCompanyIdOrderByChargeDateDescIdDesc(companyId).stream()
                .anyMatch(existing -> (!"card".equals(documentType) || excludeId == null
                        || !java.util.Objects.equals(existing.getId(), excludeId))
                        && existing.getVendor().getId().equals(vendorId)
                        && existing.getStatus() != CreditCardChargeStatus.VOIDED
                        && normalizedReference.equals(normalizeVendorDocumentReference(existing.getVendorDocumentReference())));
        boolean duplicateCheque = writtenChequeRepository
                .findAllByCompanyIdOrderByChequeDateDescIdDesc(companyId).stream()
                .anyMatch(existing -> (!"cheque".equals(documentType) || excludeId == null
                        || !java.util.Objects.equals(existing.getId(), excludeId))
                        && existing.getVendor().getId().equals(vendorId)
                        && existing.getStatus() != WrittenChequeStatus.VOIDED
                        && normalizedReference.equals(normalizeVendorDocumentReference(existing.getVendorDocumentReference())));
        if (duplicateBill || duplicateCard || duplicateCheque) {
            throw new IllegalArgumentException(
                    "This supplier document reference is already used for this vendor in the company");
        }
    }

    public static String normalizeVendorDocumentReference(String reference) {
        if (reference == null || reference.isBlank()) return null;
        String normalized = java.text.Normalizer.normalize(reference, java.text.Normalizer.Form.NFKC)
                .trim().replaceAll("\\s+", " ").toUpperCase(java.util.Locale.ROOT);
        if (normalized.length() > 120) {
            throw new IllegalArgumentException("Supplier document reference cannot exceed 120 characters");
        }
        return normalized;
    }

    public List<Bill> getBillsByVendorId(Long vendorId) {
        return billRepository.findByCompanyIdAndVendorIdOrderByBillNumberDesc(companyContext.requireCompanyId(), vendorId);
    }

    public List<Bill> getBillsByStatus(BillStatus status) {
        return billRepository.findByCompanyIdAndStatusOrderByBillNumberDesc(companyContext.requireCompanyId(), status);
    }

    public List<Bill> getBillsByDateRange(LocalDate startDate, LocalDate endDate) {
        return billRepository.findByCompanyIdAndBillDateBetweenOrderByBillDateDesc(
                companyContext.requireCompanyId(), startDate, endDate);
    }

    public List<Bill> getAllBills() {
        return billRepository.findAllByCompanyIdOrderByBillNumberDesc(companyContext.requireCompanyId());
    }

    @Transactional
    public Bill markBillAsReceived(Long id) {
        Optional<Bill> bill = billRepository.findLockedByIdAndCompanyId(id, companyContext.requireCompanyId());
        if (bill.isPresent()) {
            if (bill.get().getStatus() != BillStatus.DRAFT) {
                throw new IllegalStateException("Only draft bills can be marked as received");
            }
            bill.get().setStatus(BillStatus.RECEIVED);
            Bill received = billRepository.save(bill.get());
            billPostingService.postBill(received);
            return received;
        }
        return null;
    }

    @Transactional
    public Bill cancelBill(Long id, String reason) {
        String cancellationReason = requiredCancellationReason(reason);
        Optional<Bill> bill = billRepository.findLockedByIdAndCompanyId(id, companyContext.requireCompanyId());
        if (bill.isPresent()) {
            Bill b = bill.get();
            if (b.getStatus() == BillStatus.CANCELLED) {
                throw new IllegalStateException("Bill is already cancelled");
            }
            if (b.getStatus() == BillStatus.PAID
                    || b.getPaidAmount() != null && b.getPaidAmount().signum() > 0
                    || b.getCreditedAmount().signum() > 0) {
                throw new IllegalStateException("Refund or void bill payments before cancelling the bill");
            }
            billPostingService.reverseBill(b, "Bill cancelled: " + cancellationReason);
            b.setStatus(BillStatus.CANCELLED);
            b.setCancellationReason(cancellationReason);
            b.setCancelledAt(LocalDateTime.now());
            return billRepository.save(b);
        }
        return null;
    }

    public List<Bill> getOverdueBills() {
        List<Bill> bills = billRepository.findByCompanyIdAndStatusOrderByBillNumberDesc(
                companyContext.requireCompanyId(), BillStatus.RECEIVED);
        return bills.stream()
            .filter(b -> b.getDueDate().isBefore(LocalDate.now()))
            .toList();
    }

    void calculateBillTotals(Bill bill, String regimeCode) {
        String province = bill.getVendor() != null ? bill.getVendor().getProvince() : null;
        if (province == null || province.isBlank()) {
            province = companyContext.requireCompany().getDefaultTaxProvince();
        }
        String effectiveCode = regimeCode != null ? regimeCode : (province != null ? province : "QC");

        Optional<TaxCode> taxCodeOpt = taxCodeService.getAllCodes().stream()
                .filter(c -> c.getCode().equals(effectiveCode))
                .findFirst();

        BigDecimal subtotal = bill.getLineItems().stream()
                .map(BillLineItem::calculateTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        bill.setSubtotal(subtotal);

        BigDecimal gst = BigDecimal.ZERO;
        BigDecimal hst = BigDecimal.ZERO;
        BigDecimal qst = BigDecimal.ZERO;
        BigDecimal other = BigDecimal.ZERO;

        if (taxCodeOpt.isPresent() && taxCodeOpt.get().getPurchaseTaxGroup() != null) {
            TaxCalculationService.Breakdown breakdown = taxCalculationService.calculate(
                    taxCodeOpt.get().getPurchaseTaxGroup(), subtotal, false, bill.getCompany());
            gst = breakdown.gst();
            hst = breakdown.hst();
            qst = breakdown.qst();
            other = breakdown.other();
            for (TaxDocumentLine line : breakdown.lines()) {
                line.setBill(bill);
            }
            bill.setTaxLines(breakdown.lines());
        } else {
            bill.setTaxLines(List.of());
            // Fallback to legacy static rates if no tax code/group found
            TaxRegime regime = invoiceService.resolveRegime(province, regimeCode);
            gst = subtotal.multiply(regime.gstRate()).setScale(2, java.math.RoundingMode.HALF_UP);
            hst = subtotal.multiply(regime.hstRate()).setScale(2, java.math.RoundingMode.HALF_UP);
            qst = subtotal.multiply(regime.qstRate()).setScale(2, java.math.RoundingMode.HALF_UP);
        }

        bill.setGstAmount(gst);
        bill.setHstAmount(hst);
        bill.setQstAmount(qst);
        bill.setOtherTaxAmount(other);
        bill.setTotalAmount(subtotal.add(gst).add(hst).add(qst).add(other));
    }

    private String effectiveRegimeCode(Bill bill, String regimeCode) {
        if (regimeCode != null && !regimeCode.isBlank()) {
            return regimeCode;
        }
        if (bill.getTaxRegime() != null && !bill.getTaxRegime().isBlank()) {
            return bill.getTaxRegime();
        }
        String province = bill.getVendor() != null ? bill.getVendor().getProvince() : null;
        return province != null && !province.isBlank()
                ? province : companyContext.requireCompany().getDefaultTaxProvince();
    }

    @Transactional
    public void deleteBill(Long id) {
        Optional<Bill> bill = billRepository.findByIdAndCompanyId(id, companyContext.requireCompanyId());
        if (bill.isPresent() && bill.get().getStatus() != BillStatus.DRAFT) {
            throw new IllegalStateException("Only draft bills can be deleted; cancel received bills with a reason");
        }
        bill.ifPresent(b -> billPostingService.reverseBill(b, "Bill deleted"));
        bill.ifPresent(billRepository::delete);
    }

    private String requiredCancellationReason(String reason) {
        if (reason == null || reason.isBlank() || reason.trim().length() > 1000) {
            throw new IllegalArgumentException("A cancellation reason of up to 1000 characters is required");
        }
        return reason.trim();
    }

    private Long requiredId(Vendor vendor) {
        if (vendor == null || vendor.getId() == null) {
            throw new IllegalArgumentException("A vendor is required");
        }
        return vendor.getId();
    }

    private void resolveExpenseAccounts(Bill bill, Long companyId) {
        if (bill.getLineItems() == null) {
            return;
        }
        for (BillLineItem line : bill.getLineItems()) {
            if (line.getExpenseAccount() != null) {
                Long accountId = line.getExpenseAccount().getId();
                if (accountId == null) {
                    throw new IllegalArgumentException("Expense account is invalid");
                }
                line.setExpenseAccount(accountRepository.findByIdAndCompanyId(accountId, companyId)
                        .orElseThrow(() -> new IllegalArgumentException("Expense account not found")));
            }
        }
    }
}
