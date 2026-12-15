package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.CustomerRepository;
import com.cogitosum.repository.InvoiceRepository;
import com.cogitosum.repository.SalesQuoteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class SalesQuoteService {
    private final SalesQuoteRepository quoteRepository;
    private final CustomerRepository customerRepository;
    private final CurrentCompanyContext companyContext;
    private final InvoiceService invoiceService;
    private final InvoiceRepository invoiceRepository;

    public SalesQuoteService(SalesQuoteRepository quoteRepository, CustomerRepository customerRepository,
                             CurrentCompanyContext companyContext, InvoiceService invoiceService,
                             InvoiceRepository invoiceRepository) {
        this.quoteRepository = quoteRepository;
        this.customerRepository = customerRepository;
        this.companyContext = companyContext;
        this.invoiceService = invoiceService;
        this.invoiceRepository = invoiceRepository;
    }

    @Transactional
    public List<SalesQuote> findAll() {
        List<SalesQuote> quotes =
                quoteRepository.findAllByCompanyIdOrderByQuoteDateDescQuoteNumberDesc(companyContext.requireCompanyId());
        quotes.forEach(this::refreshExpiry);
        return quotes;
    }

    @Transactional
    public SalesQuote get(Long id) {
        SalesQuote quote = quoteRepository.findByIdAndCompanyId(id, companyContext.requireCompanyId())
                .orElseThrow(() -> new IllegalArgumentException("Quote not found"));
        refreshExpiry(quote);
        return quote;
    }

    public String suggestNextNumber() {
        return quoteRepository.findTopByCompanyIdOrderByIdDesc(companyContext.requireCompanyId())
                .map(SalesQuote::getQuoteNumber).map(SalesQuoteService::increment).orElse("QUO-001");
    }

    @Transactional
    public SalesQuote create(Long customerId, String quoteNumber, LocalDate quoteDate, LocalDate validUntil,
                             int paymentTermsDays, String taxRegime, String notes,
                             List<String> descriptions, List<BigDecimal> quantities, List<BigDecimal> unitPrices) {
        Long companyId = companyContext.requireCompanyId();
        Customer customer = customerRepository.findByIdAndCompanyId(customerId, companyId)
                .orElseThrow(() -> new IllegalArgumentException("Customer not found"));
        if (quoteDate == null || validUntil == null || validUntil.isBefore(quoteDate)) {
            throw new IllegalArgumentException("Quote expiry must be on or after the quote date");
        }
        if (paymentTermsDays < 0 || paymentTermsDays > 365) {
            throw new IllegalArgumentException("Payment terms must be between 0 and 365 days");
        }
        if (taxRegime != null && !taxRegime.isBlank() && invoiceService.findRegime(taxRegime) == null) {
            throw new IllegalArgumentException("Tax treatment is not available");
        }
        if (descriptions == null || quantities == null || unitPrices == null
                || descriptions.size() != quantities.size() || descriptions.size() != unitPrices.size()) {
            throw new IllegalArgumentException("Quote lines are incomplete");
        }
        SalesQuote quote = new SalesQuote();
        quote.setCompany(companyContext.requireCompany());
        quote.setCustomer(customer);
        quote.setQuoteNumber(quoteNumber == null || quoteNumber.isBlank() ? suggestNextNumber() : quoteNumber.trim());
        quote.setQuoteDate(quoteDate);
        quote.setValidUntil(validUntil);
        quote.setPaymentTermsDays(paymentTermsDays);
        quote.setTaxRegime(taxRegime == null || taxRegime.isBlank() ? customer.getProvince() : taxRegime);
        quote.setNotes(notes == null || notes.isBlank() ? null : notes.trim());
        Invoice calculation = new Invoice();
        calculation.setCompany(quote.getCompany());
        calculation.setCustomer(customer);
        List<LineItem> calculationLines = new ArrayList<>();
        int lineNumber = 0;
        for (int i = 0; i < descriptions.size(); i++) {
            String description = descriptions.get(i);
            BigDecimal quantity = quantities.get(i);
            BigDecimal unitPrice = unitPrices.get(i);
            if (description == null || description.isBlank()) continue;
            if (description.trim().length() > 1000 || quantity == null || quantity.signum() <= 0
                    || unitPrice == null || unitPrice.signum() < 0) {
                throw new IllegalArgumentException("Quote line values are invalid");
            }
            SalesQuoteLine line = new SalesQuoteLine();
            line.setQuote(quote);
            line.setLineNumber(++lineNumber);
            line.setDescription(description.trim());
            line.setQuantity(quantity);
            line.setUnitPrice(unitPrice);
            quote.getLines().add(line);
            LineItem invoiceLine = new LineItem();
            invoiceLine.setInvoice(calculation);
            invoiceLine.setDescription(line.getDescription());
            invoiceLine.setQuantity(quantity);
            invoiceLine.setUnitPrice(unitPrice);
            calculationLines.add(invoiceLine);
        }
        if (quote.getLines().isEmpty()) throw new IllegalArgumentException("Quote must have at least one line");
        calculation.setLineItems(calculationLines);
        invoiceService.calculateInvoiceTotals(calculation, quote.getTaxRegime());
        quote.setTaxRegime(calculation.getTaxRegime());
        quote.setSubtotal(calculation.getSubtotal());
        quote.setGstAmount(calculation.getGstAmount());
        quote.setHstAmount(calculation.getHstAmount());
        quote.setQstAmount(calculation.getQstAmount());
        quote.setOtherTaxAmount(calculation.getOtherTaxAmount());
        quote.setTotalAmount(calculation.getTotalAmount());
        for (TaxDocumentLine source : calculation.getTaxLines()) {
            SalesQuoteTaxLine snapshot = new SalesQuoteTaxLine();
            snapshot.setQuote(quote);
            snapshot.setTaxItem(source.getTaxItem());
            snapshot.setTaxItemCode(source.getTaxItemCode());
            snapshot.setTaxItemName(source.getTaxItemName());
            snapshot.setTaxRate(source.getTaxRate());
            snapshot.setAgencyCode(source.getAgencyCode());
            snapshot.setAgencyName(source.getAgencyName());
            snapshot.setPayableAccountNumber(source.getPayableAccountNumber());
            snapshot.setItcAccountNumber(source.getItcAccountNumber());
            snapshot.setSalesReturnLine(source.getSalesReturnLine());
            snapshot.setPurchaseReturnLine(source.getPurchaseReturnLine());
            snapshot.setTaxableBase(source.getTaxableBase());
            snapshot.setTaxAmount(source.getTaxAmount());
            quote.getTaxLines().add(snapshot);
        }
        return quoteRepository.save(quote);
    }

    @Transactional
    public SalesQuote markSent(Long id) {
        SalesQuote quote = locked(id);
        requireStatus(quote, SalesQuoteStatus.DRAFT);
        refreshExpiry(quote);
        if (quote.getStatus() == SalesQuoteStatus.EXPIRED) return quote;
        quote.setStatus(SalesQuoteStatus.SENT);
        return quoteRepository.save(quote);
    }

    @Transactional
    public SalesQuote accept(Long id) {
        SalesQuote quote = locked(id);
        refreshExpiry(quote);
        if (quote.getStatus() == SalesQuoteStatus.EXPIRED) return quote;
        if (quote.getStatus() != SalesQuoteStatus.DRAFT && quote.getStatus() != SalesQuoteStatus.SENT) {
            throw new IllegalStateException("Only a current draft or sent quote can be accepted");
        }
        if (quote.getValidUntil().isBefore(LocalDate.now())) {
            quote.setStatus(SalesQuoteStatus.EXPIRED);
            return quoteRepository.save(quote);
        }
        quote.setStatus(SalesQuoteStatus.ACCEPTED);
        return quoteRepository.save(quote);
    }

    @Transactional
    public SalesQuote close(Long id, SalesQuoteStatus status) {
        if (status != SalesQuoteStatus.REJECTED && status != SalesQuoteStatus.CANCELLED) {
            throw new IllegalArgumentException("Unsupported quote status");
        }
        SalesQuote quote = locked(id);
        if (quote.getStatus() != SalesQuoteStatus.DRAFT && quote.getStatus() != SalesQuoteStatus.SENT) {
            throw new IllegalStateException("Only draft or sent quotes can be closed");
        }
        quote.setStatus(status);
        return quoteRepository.save(quote);
    }

    @Transactional
    public Invoice convertToInvoice(Long id) {
        SalesQuote quote = locked(id);
        refreshExpiry(quote);
        if (quote.getStatus() != SalesQuoteStatus.ACCEPTED) {
            throw new IllegalStateException("Only an accepted quote can be converted");
        }
        Invoice invoice = new Invoice();
        invoice.setCustomer(quote.getCustomer());
        invoice.setInvoiceDate(quote.getQuoteDate());
        invoice.setDueDate(quote.getQuoteDate().plusDays(quote.getPaymentTermsDays()));
        invoice.setNotes(quote.getNotes());
        invoice.setStatus(InvoiceStatus.DRAFT);
        List<LineItem> lines = quote.getLines().stream().map(line -> {
            LineItem copy = new LineItem();
            copy.setInvoice(invoice);
            copy.setDescription(line.getDescription());
            copy.setQuantity(line.getQuantity());
            copy.setUnitPrice(line.getUnitPrice());
            return copy;
        }).toList();
        invoice.setLineItems(new ArrayList<>(lines));
        Invoice saved = invoiceService.createInvoice(invoice, quote.getTaxRegime());
        invoiceService.applyQuoteTaxSnapshot(saved.getId(), quote);
        quote.setConvertedInvoice(invoiceRepository.findByIdAndCompanyId(saved.getId(),
                companyContext.requireCompanyId()).orElseThrow());
        quote.setStatus(SalesQuoteStatus.CONVERTED);
        quoteRepository.save(quote);
        return saved;
    }

    private SalesQuote locked(Long id) {
        return quoteRepository.findLockedByIdAndCompanyId(id, companyContext.requireCompanyId())
                .orElseThrow(() -> new IllegalArgumentException("Quote not found"));
    }

    private void refreshExpiry(SalesQuote quote) {
        if ((quote.getStatus() == SalesQuoteStatus.DRAFT || quote.getStatus() == SalesQuoteStatus.SENT)
                && quote.getValidUntil().isBefore(LocalDate.now())) {
            quote.setStatus(SalesQuoteStatus.EXPIRED);
            quoteRepository.save(quote);
        }
    }

    private void requireStatus(SalesQuote quote, SalesQuoteStatus status) {
        if (quote.getStatus() != status) throw new IllegalStateException("Quote status transition is not permitted");
    }

    private static String increment(String number) {
        Matcher matcher = Pattern.compile("^(.*?)(\\d+)$").matcher(number == null ? "" : number);
        if (!matcher.matches()) return number + "-001";
        long next = Long.parseLong(matcher.group(2)) + 1;
        return matcher.group(1) + String.format("%0" + matcher.group(2).length() + "d", next);
    }
}
