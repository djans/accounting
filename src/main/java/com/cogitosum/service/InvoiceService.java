package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.InvoiceRepository;
import com.cogitosum.repository.CustomerRepository;
import com.cogitosum.repository.CreditNoteRepository;
import com.cogitosum.repository.CreditNoteRefundRepository;
import com.cogitosum.repository.CreditNoteAllocationRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class InvoiceService {

    @Autowired
    private InvoiceRepository invoiceRepository;

    @Autowired
    private InvoicePostingService invoicePostingService;

    @Autowired
    private TaxCodeService taxCodeService;

    @Autowired
    private TaxCalculationService taxCalculationService;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private CurrentCompanyContext companyContext;

    @Autowired
    private InvoicePdfService invoicePdfService;

    @Autowired
    private CreditNoteRepository creditNoteRepository;

    @Autowired
    private CreditNoteRefundRepository creditNoteRefundRepository;

    @Autowired
    private CreditNoteAllocationRepository creditNoteAllocationRepository;
    
    // Canadian tax rates - default federal GST when no province match
    private static final BigDecimal GST_RATE = new BigDecimal("0.05");      // 5% TPS
    private static final BigDecimal HST_RATE = new BigDecimal("0.00");      // HST provinces only
    private static final BigDecimal QST_RATE = new BigDecimal("0.09975");   // 9.975% TVQ (Quebec)

    public static final List<TaxRegime> REGIMES = List.of(
        new TaxRegime("QC", "Québec (TPS 5% + TVQ 9,975%)", GST_RATE, BigDecimal.ZERO, QST_RATE),
        new TaxRegime("ON", "Ontario (HST 13%)", BigDecimal.ZERO, new BigDecimal("0.13"), BigDecimal.ZERO),
        new TaxRegime("MARITIME", "Maritimes (HST 15%)", BigDecimal.ZERO, new BigDecimal("0.15"), BigDecimal.ZERO),
        new TaxRegime("FED", "Fédéral seulement (TPS 5%)", GST_RATE, BigDecimal.ZERO, BigDecimal.ZERO),
        new TaxRegime("EXEMPT", "Hors taxe / Exonéré", BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)
    );

    public List<TaxRegime> getRegimes() {
        List<TaxCode> codes = taxCodeService.getActiveCodes();
        return codes.isEmpty()
                ? REGIMES
                : codes.stream().map(code -> taxCalculationService.toRegime(code, true)).toList();
    }

    public TaxRegime findRegime(String code) {
        if (code == null) return null;
        return getRegimes().stream().filter(r -> r.code().equals(code)).findFirst()
                .orElseGet(() -> REGIMES.stream().filter(r -> r.code().equals(code)).findFirst().orElse(null));
    }
    
    @Transactional
    public Invoice createInvoice(Invoice invoice) {
        return createInvoice(invoice, null);
    }

    @Transactional
    public Invoice createInvoice(Invoice invoice, String regimeCode) {
        return createInvoice(invoice, regimeCode, false, null);
    }

    @Transactional
    public Invoice createInvoice(Invoice invoice, String regimeCode, boolean finalInvoice, String finalTemplateId) {
        Long companyId = companyContext.requireCompanyId();
        invoice.setCompany(companyContext.requireCompany());
        invoice.setCustomer(customerRepository.findByIdAndCompanyId(requiredId(invoice.getCustomer(), "customer"), companyId)
                .orElseThrow(() -> new IllegalArgumentException("Customer not found")));
        if (invoice.getInvoiceNumber() == null || invoice.getInvoiceNumber().isEmpty()) {
            invoice.setInvoiceNumber(suggestNextInvoiceNumber());
        }
        if (invoice.getInvoiceDate() == null) {
            invoice.setInvoiceDate(LocalDate.now());
        }
        if (invoice.getDueDate() == null) {
            invoice.setDueDate(LocalDate.now().plusDays(30));
        }
        calculateInvoiceTotals(invoice, regimeCode);
        invoice.setTaxRegime(regimeCode != null ? regimeCode : invoice.getCustomer().getProvince());

        Invoice saved = invoiceRepository.save(invoice);
        if (finalInvoice) {
            saved = finalizeInvoice(saved.getId(), finalTemplateId);
            if (saved == null) {
                throw new IllegalStateException("Could not issue the final invoice");
            }
        }
        return saved;
    }

    @Transactional
    void applyQuoteTaxSnapshot(Long invoiceId, SalesQuote quote) {
        Invoice invoice = invoiceRepository.findByIdAndCompanyId(invoiceId, companyContext.requireCompanyId())
                .orElseThrow(() -> new IllegalArgumentException("Invoice not found"));
        invoice.setSubtotal(quote.getSubtotal());
        invoice.setGstAmount(quote.getGstAmount());
        invoice.setHstAmount(quote.getHstAmount());
        invoice.setQstAmount(quote.getQstAmount());
        invoice.setOtherTaxAmount(quote.getOtherTaxAmount());
        invoice.setTotalAmount(quote.getTotalAmount());
        invoice.getTaxLines().clear();
        for (SalesQuoteTaxLine snapshot : quote.getTaxLines()) {
            TaxDocumentLine line = new TaxDocumentLine();
            line.setCompany(invoice.getCompany());
            line.setInvoice(invoice);
            line.setTaxItem(snapshot.getTaxItem());
            line.setTaxItemCode(snapshot.getTaxItemCode());
            line.setTaxItemName(snapshot.getTaxItemName());
            line.setTaxRate(snapshot.getTaxRate());
            line.setAgencyCode(snapshot.getAgencyCode());
            line.setAgencyName(snapshot.getAgencyName());
            line.setPayableAccountNumber(snapshot.getPayableAccountNumber());
            line.setItcAccountNumber(snapshot.getItcAccountNumber());
            line.setSalesReturnLine(snapshot.getSalesReturnLine());
            line.setPurchaseReturnLine(snapshot.getPurchaseReturnLine());
            line.setSalesTax(true);
            line.setTaxableBase(snapshot.getTaxableBase());
            line.setTaxAmount(snapshot.getTaxAmount());
            invoice.getTaxLines().add(line);
        }
        invoiceRepository.save(invoice);
    }

    public Invoice updateInvoice(Long id, Invoice invoice) {
        return updateInvoice(id, invoice, null);
    }

    @Transactional
    public Invoice updateInvoice(Long id, Invoice invoice, String regimeCode) {
        Long companyId = companyContext.requireCompanyId();
        Optional<Invoice> existingInvoice = invoiceRepository.findByIdAndCompanyId(id, companyId);
        if (existingInvoice.isPresent()) {
            Invoice inv = existingInvoice.get();
            if (!canEdit(inv)) {
                throw new IllegalStateException("Only draft invoices can be edited");
            }
            // A legacy draft may already have been posted. Reverse that entry before
            // replacing the draft so its old amounts do not remain in the ledger.
            invoicePostingService.reverseInvoice(inv, "Draft invoice edited");
            List<LineItem> updatedLineItems = invoice.getLineItems() == null
                    ? List.of()
                    : invoice.getLineItems();
            inv.getLineItems().clear();
            inv.setCustomer(customerRepository.findByIdAndCompanyId(requiredId(invoice.getCustomer(), "customer"), companyId)
                    .orElseThrow(() -> new IllegalArgumentException("Customer not found")));
            inv.setInvoiceNumber(invoice.getInvoiceNumber());
            inv.setInvoiceDate(invoice.getInvoiceDate());
            inv.setDueDate(invoice.getDueDate());
            inv.setNotes(invoice.getNotes());
            inv.setTaxRegime(regimeCode != null ? regimeCode : inv.getTaxRegime());
            for (LineItem lineItem : updatedLineItems) {
                lineItem.setInvoice(inv);
                inv.getLineItems().add(lineItem);
            }
            calculateInvoiceTotals(inv, regimeCode);
            Invoice saved = invoiceRepository.save(inv);
            return saved;
        }
        return null;
    }

    public boolean canEdit(Invoice invoice) {
        return invoice.getStatus() == InvoiceStatus.DRAFT;
    }

    public String suggestNextInvoiceNumber() {
        return invoiceRepository.findTopByCompanyIdOrderByIdDesc(companyContext.requireCompanyId())
            .map(Invoice::getInvoiceNumber)
            .map(this::incrementInvoiceNumber)
            .orElse("INV-001");
    }

    private String incrementInvoiceNumber(String number) {
        Matcher matcher = Pattern.compile("^(.*?)(\\d+)$").matcher(number == null ? "" : number);
        if (!matcher.matches()) return number + "-001";
        String prefix = matcher.group(1);
        String digits = matcher.group(2);
        long next = Long.parseLong(digits) + 1;
        return prefix + String.format("%0" + digits.length() + "d", next);
    }

    public Invoice duplicateInvoice(Long id) {
        Invoice source = invoiceRepository.findByIdAndCompanyId(id, companyContext.requireCompanyId())
            .orElseThrow(() -> new IllegalArgumentException("Invoice not found"));
        Invoice copy = new Invoice();
        copy.setCompany(companyContext.requireCompany());
        copy.setInvoiceNumber(suggestNextInvoiceNumber());
        copy.setCustomer(source.getCustomer());
        copy.setInvoiceDate(LocalDate.now());
        copy.setDueDate(source.getDueDate());
        copy.setStatus(InvoiceStatus.DRAFT);
        copy.setNotes(source.getNotes());
        copy.setTaxRegime(source.getTaxRegime());
        List<LineItem> items = source.getLineItems().stream().map(line -> {
            LineItem copyLine = new LineItem();
            copyLine.setInvoice(copy);
            copyLine.setDescription(line.getDescription());
            copyLine.setQuantity(line.getQuantity());
            copyLine.setUnitPrice(line.getUnitPrice());
            return copyLine;
        }).toList();
        copy.setLineItems(new java.util.ArrayList<>(items));
        calculateInvoiceTotals(copy, null);
        return invoiceRepository.save(copy);
    }
    public Optional<Invoice> getInvoiceById(Long id) {
        return invoiceRepository.findByIdAndCompanyId(id, companyContext.requireCompanyId());
    }
    
    public Optional<Invoice> getInvoiceByInvoiceNumber(String invoiceNumber) {
        return invoiceRepository.findByCompanyIdAndInvoiceNumber(companyContext.requireCompanyId(), invoiceNumber);
    }
    
    public List<Invoice> getInvoicesByCustomerId(Long customerId) {
        return invoiceRepository.findByCompanyIdAndCustomerIdOrderByInvoiceNumberDesc(
                companyContext.requireCompanyId(), customerId);
    }

    public List<Invoice> getInvoicesByStatus(InvoiceStatus status) {
        return invoiceRepository.findByCompanyIdAndStatusOrderByInvoiceNumberDesc(companyContext.requireCompanyId(), status);
    }

    public List<Invoice> getInvoicesByDateRange(LocalDate startDate, LocalDate endDate) {
        return invoiceRepository.findByCompanyIdAndInvoiceDateBetweenOrderByInvoiceDateDesc(
                companyContext.requireCompanyId(), startDate, endDate);
    }

    public List<Invoice> getAllInvoices() {
        return invoiceRepository.findAllByCompanyIdOrderByInvoiceNumberDesc(companyContext.requireCompanyId());
    }

    public List<Invoice> getUnpaidInvoices() {
        return getAllInvoices().stream()
                .filter(this::isOpenForPayment)
                .toList();
    }
    
    @Transactional
    public Invoice markInvoiceAsSent(Long id) {
        return finalizeInvoice(id, InvoiceTemplateService.STANDARD_TEMPLATE_ID);
    }

    @Transactional
    public Invoice finalizeInvoice(Long id, String finalTemplateId) {
        Optional<Invoice> invoice = invoiceRepository.findLockedByIdAndCompanyId(
                id, companyContext.requireCompanyId());
        if (invoice.isPresent()) {
            Invoice inv = invoice.get();
            if (inv.getStatus() != InvoiceStatus.DRAFT) {
                throw new IllegalStateException("Only draft invoices can be sent");
            }
            if (invoicePostingService.hasPostedJournal(inv)) {
                invoicePostingService.reverseInvoice(inv, "Reposting invoice");
            }
            inv.setStatus(InvoiceStatus.SENT);
            Invoice saved = invoiceRepository.save(inv);
            invoicePostingService.postInvoice(saved);
            byte[] pdf = invoicePdfService.createInvoicePdf(saved, finalTemplateId);
            invoicePdfService.storeFinalPdf(saved.getId(), pdf);
            return saved;
        }
        return null;
    }
    
    public Invoice markInvoiceAsViewed(Long id) {
        Optional<Invoice> invoice = invoiceRepository.findByIdAndCompanyId(id, companyContext.requireCompanyId());
        if (invoice.isPresent()) {
            invoice.get().setStatus(InvoiceStatus.VIEWED);
            return invoiceRepository.save(invoice.get());
        }
        return null;
    }
    
    @Transactional
    public Invoice cancelInvoice(Long id, String reason) {
        String cancellationReason = requiredCancellationReason(reason);
        Optional<Invoice> invoice = invoiceRepository.findLockedByIdAndCompanyId(
                id, companyContext.requireCompanyId());
        if (invoice.isPresent()) {
            Invoice inv = invoice.get();
            if (inv.getStatus() == InvoiceStatus.DRAFT || inv.getStatus() == InvoiceStatus.CANCELLED) {
                throw new IllegalStateException("Only issued, active invoices can be cancelled");
            }
            if (inv.getStatus() == InvoiceStatus.PAID
                    || inv.getPaidAmount() != null && inv.getPaidAmount().signum() > 0) {
                throw new IllegalStateException("Refund invoice payments before cancelling the invoice");
            }
            if (creditNoteRepository.existsByCompanyIdAndInvoiceId(
                    companyContext.requireCompanyId(), inv.getId())) {
                throw new IllegalStateException("An invoice with credit notes cannot be cancelled");
            }
            if (creditNoteAllocationRepository.existsByCompanyIdAndTargetInvoiceIdAndReversalDateIsNull(
                    companyContext.requireCompanyId(), inv.getId())) {
                throw new IllegalStateException("Reverse applied credit before cancelling the invoice");
            }
            invoicePostingService.reverseInvoice(inv, "Invoice cancelled: " + cancellationReason);
            inv.setStatus(InvoiceStatus.CANCELLED);
            inv.setCancellationReason(cancellationReason);
            inv.setCancelledAt(LocalDateTime.now());
            return invoiceRepository.save(inv);
        }
        return null;
    }
    
    public List<Invoice> getOverdueInvoices() {
        List<Invoice> invoices = invoiceRepository.findByCompanyIdAndStatusOrderByInvoiceNumberDesc(
                companyContext.requireCompanyId(), InvoiceStatus.SENT);
        return invoices.stream()
            .filter(inv -> inv.getDueDate().isBefore(LocalDate.now()))
            .toList();
    }
    
    void calculateInvoiceTotals(Invoice invoice) {
        calculateInvoiceTotals(invoice, null);
    }

    void calculateInvoiceTotals(Invoice invoice, String regimeCode) {
        String province = invoice.getCustomer() != null ? invoice.getCustomer().getProvince() : null;
        if (province == null || province.isBlank()) {
            province = companyContext.requireCompany().getDefaultTaxProvince();
        }
        String effectiveCode = regimeCode != null ? regimeCode : (province != null ? province : "QC");
        
        Optional<TaxCode> taxCodeOpt = taxCodeService.getAllCodes().stream()
                .filter(c -> c.getCode().equals(effectiveCode))
                .findFirst();

        BigDecimal subtotal = invoice.getLineItems().stream()
                .map(LineItem::calculateTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        invoice.setSubtotal(subtotal);

        BigDecimal gst = BigDecimal.ZERO;
        BigDecimal hst = BigDecimal.ZERO;
        BigDecimal qst = BigDecimal.ZERO;
        BigDecimal other = BigDecimal.ZERO;

        if (taxCodeOpt.isPresent() && taxCodeOpt.get().getSalesTaxGroup() != null) {
            TaxCalculationService.Breakdown breakdown = taxCalculationService.calculate(
                    taxCodeOpt.get().getSalesTaxGroup(), subtotal, true, invoice.getCompany());
            gst = breakdown.gst();
            hst = breakdown.hst();
            qst = breakdown.qst();
            other = breakdown.other();
            for (TaxDocumentLine line : breakdown.lines()) {
                line.setInvoice(invoice);
            }
            invoice.setTaxLines(breakdown.lines());
        } else {
            invoice.setTaxLines(List.of());
            // Fallback to legacy static rates if no tax code/group found
            TaxRegime regime = resolveRegime(province, regimeCode);
            gst = subtotal.multiply(regime.gstRate()).setScale(2, java.math.RoundingMode.HALF_UP);
            hst = subtotal.multiply(regime.hstRate()).setScale(2, java.math.RoundingMode.HALF_UP);
            qst = subtotal.multiply(regime.qstRate()).setScale(2, java.math.RoundingMode.HALF_UP);
        }

        invoice.setGstAmount(gst);
        invoice.setHstAmount(hst);
        invoice.setQstAmount(qst);
        invoice.setOtherTaxAmount(other);
        invoice.setTotalAmount(subtotal.add(gst).add(hst).add(qst).add(other));
    }

    public String effectiveTaxRegime(Invoice invoice) {
        if (invoice.getTaxRegime() != null && !invoice.getTaxRegime().isBlank()) {
            return invoice.getTaxRegime();
        }
        if (invoice.getCustomer() == null || invoice.getCustomer().getProvince() == null
                || invoice.getCustomer().getProvince().isBlank()) {
            return companyContext.requireCompany().getDefaultTaxProvince();
        }
        String province = invoice.getCustomer().getProvince();
        return switch (province) {
            case "ON" -> "ON";
            case "NS", "NB", "NL", "PE" -> "MARITIME";
            case "QC" -> "QC";
            default -> "FED";
        };
    }

    /**
     * Resolves the effective tax rates: an explicit regime code wins, otherwise rates are
     * derived from the province. Shared with the purchase side (bills) so a single source
     * of truth governs Canadian sales-tax rates.
     */
    public TaxRegime resolveRegime(String province, String regimeCode) {
        TaxRegime regime = findRegime(regimeCode);
        if (regime != null) {
            return regime;
        }
        return new TaxRegime(province == null ? "AUTO" : province, "Auto — " + province,
            gstRateFor(province), hstRateFor(province), qstRateFor(province));
    }

    private BigDecimal gstRateFor(String province) {
        if (province == null) return GST_RATE;
        // HST provinces roll GST into HST, so the GST portion is zero.
        return switch (province) {
            case "ON", "NS", "NB", "NL", "PE" -> BigDecimal.ZERO;
            default -> GST_RATE;
        };
    }

    private BigDecimal hstRateFor(String province) {
        if (province == null) return HST_RATE;
        return switch (province) {
            case "ON" -> new BigDecimal("0.13");
            case "NS", "NB", "NL", "PE" -> new BigDecimal("0.15");
            default -> BigDecimal.ZERO;
        };
    }

    private BigDecimal qstRateFor(String province) {
        return "QC".equals(province) ? QST_RATE : BigDecimal.ZERO;
    }
    
    public List<Invoice> getUnpaidInvoicesByCustomerId(Long customerId) {
        return invoiceRepository.findByCompanyIdAndCustomerIdOrderByInvoiceNumberDesc(
                companyContext.requireCompanyId(), customerId).stream()
                .filter(this::isOpenForPayment)
                .toList();
    }

    public BigDecimal getOutstandingAmount(Invoice invoice) {
        BigDecimal paidAmount = invoice.getPaidAmount() == null ? BigDecimal.ZERO : invoice.getPaidAmount();
        BigDecimal creditedAmount = invoice.getId() == null ? BigDecimal.ZERO
                : creditNoteRepository.sumTotalByCompanyIdAndInvoiceIdAndStatus(
                        companyContext.requireCompanyId(), invoice.getId(), CreditNoteStatus.ISSUED);
        BigDecimal refundedAmount = invoice.getId() == null ? BigDecimal.ZERO
                : creditNoteRefundRepository.sumByCompanyIdAndInvoiceId(
                        companyContext.requireCompanyId(), invoice.getId());
        BigDecimal allocatedFromInvoice = invoice.getId() == null ? BigDecimal.ZERO
                : creditNoteAllocationRepository.sumByCompanyIdAndSourceInvoiceId(
                        companyContext.requireCompanyId(), invoice.getId());
        BigDecimal allocatedToInvoice = invoice.getId() == null ? BigDecimal.ZERO
                : creditNoteAllocationRepository.sumByCompanyIdAndTargetInvoiceId(
                        companyContext.requireCompanyId(), invoice.getId());
        return invoice.getTotalAmount().subtract(paidAmount)
                .subtract(creditedAmount == null ? BigDecimal.ZERO : creditedAmount)
                .add(refundedAmount == null ? BigDecimal.ZERO : refundedAmount)
                .add(allocatedFromInvoice == null ? BigDecimal.ZERO : allocatedFromInvoice)
                .subtract(allocatedToInvoice == null ? BigDecimal.ZERO : allocatedToInvoice);
    }

    private boolean isOpenForPayment(Invoice invoice) {
        InvoiceStatus status = invoice.getStatus();
        return status != null
                && status != InvoiceStatus.PAID
                && status != InvoiceStatus.CANCELLED
                && status != InvoiceStatus.DRAFT
                && status != InvoiceStatus.REFUNDED
                && getOutstandingAmount(invoice).compareTo(BigDecimal.ZERO) > 0;
    }

    public java.math.BigDecimal getCustomerBalance(Long customerId) {
        return getInvoicesByCustomerId(customerId).stream()
                .filter(invoice -> invoice.getStatus() != null
                        && invoice.getStatus() != InvoiceStatus.DRAFT
                        && invoice.getStatus() != InvoiceStatus.CANCELLED
                        && invoice.getStatus() != InvoiceStatus.REFUNDED)
                .map(this::getOutstandingAmount)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
    }

    @Transactional
    public void deleteInvoice(Long id) {
        Optional<Invoice> invoice = invoiceRepository.findByIdAndCompanyId(id, companyContext.requireCompanyId());
        if (invoice.isPresent() && invoice.get().getStatus() != InvoiceStatus.DRAFT) {
            throw new IllegalStateException("Only draft invoices can be deleted; cancel issued invoices with a reason");
        }
        invoice.ifPresent(inv -> invoicePostingService.reverseInvoice(inv, "Invoice deleted"));
        invoice.ifPresent(invoiceRepository::delete);
    }

    private String requiredCancellationReason(String reason) {
        if (reason == null || reason.isBlank() || reason.trim().length() > 1000) {
            throw new IllegalArgumentException("A cancellation reason of up to 1000 characters is required");
        }
        return reason.trim();
    }

    private Long requiredId(Object related, String name) {
        if (!(related instanceof Customer customer) || customer.getId() == null) {
            throw new IllegalArgumentException("A " + name + " is required");
        }
        return customer.getId();
    }
}
