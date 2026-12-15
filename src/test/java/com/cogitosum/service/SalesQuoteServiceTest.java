package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.CustomerRepository;
import com.cogitosum.repository.InvoiceRepository;
import com.cogitosum.repository.SalesQuoteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SalesQuoteServiceTest {
    @Mock private SalesQuoteRepository quoteRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private CurrentCompanyContext companyContext;
    @Mock private InvoiceService invoiceService;
    @Mock private InvoiceRepository invoiceRepository;
    private SalesQuoteService service;

    @BeforeEach
    void setUp() {
        service = new SalesQuoteService(quoteRepository, customerRepository, companyContext,
                invoiceService, invoiceRepository);
        when(companyContext.requireCompanyId()).thenReturn(7L);
    }

    @Test
    void acceptingQuoteCreatesTheSalesOrderWithoutCreatingAccountingDocument() {
        SalesQuote quote = quote(SalesQuoteStatus.SENT);
        when(quoteRepository.findLockedByIdAndCompanyId(3L, 7L)).thenReturn(Optional.of(quote));
        when(quoteRepository.save(quote)).thenReturn(quote);

        assertEquals(SalesQuoteStatus.ACCEPTED, service.accept(3L).getStatus());
        assertThrows(IllegalStateException.class, () -> service.accept(3L));
        verifyNoInteractions(invoiceService, invoiceRepository);
    }

    @Test
    void quoteStateTransitionsOnlyAllowValidSingleStepChanges() {
        SalesQuote draft = quote(SalesQuoteStatus.DRAFT);
        when(quoteRepository.findLockedByIdAndCompanyId(3L, 7L)).thenReturn(Optional.of(draft));
        when(quoteRepository.save(draft)).thenReturn(draft);

        assertEquals(SalesQuoteStatus.SENT, service.markSent(3L).getStatus());
        assertThrows(IllegalStateException.class, () -> service.markSent(3L));

        SalesQuote draftForAcceptance = quote(SalesQuoteStatus.DRAFT);
        when(quoteRepository.findLockedByIdAndCompanyId(4L, 7L))
                .thenReturn(Optional.of(draftForAcceptance));
        when(quoteRepository.save(draftForAcceptance)).thenReturn(draftForAcceptance);
        assertEquals(SalesQuoteStatus.ACCEPTED, service.accept(4L).getStatus());

        SalesQuote draftForRejection = quote(SalesQuoteStatus.DRAFT);
        when(quoteRepository.findLockedByIdAndCompanyId(5L, 7L))
                .thenReturn(Optional.of(draftForRejection));
        when(quoteRepository.save(draftForRejection)).thenReturn(draftForRejection);
        assertEquals(SalesQuoteStatus.REJECTED,
                service.close(5L, SalesQuoteStatus.REJECTED).getStatus());

        SalesQuote sentForCancellation = quote(SalesQuoteStatus.SENT);
        when(quoteRepository.findLockedByIdAndCompanyId(6L, 7L))
                .thenReturn(Optional.of(sentForCancellation));
        when(quoteRepository.save(sentForCancellation)).thenReturn(sentForCancellation);
        assertEquals(SalesQuoteStatus.CANCELLED,
                service.close(6L, SalesQuoteStatus.CANCELLED).getStatus());
        assertThrows(IllegalStateException.class,
                () -> service.close(6L, SalesQuoteStatus.REJECTED));
        assertThrows(IllegalArgumentException.class,
                () -> service.close(6L, SalesQuoteStatus.ACCEPTED));

        verifyNoInteractions(invoiceService, invoiceRepository);
    }

    @Test
    void conversionCreatesOneDraftInvoiceAndPreservesCommercialTermsAndSnapshots() {
        SalesQuote quote = quote(SalesQuoteStatus.ACCEPTED);
        SalesQuoteLine line = new SalesQuoteLine();
        line.setQuote(quote);
        line.setLineNumber(1);
        line.setDescription("Consulting");
        line.setQuantity(new BigDecimal("2.00"));
        line.setUnitPrice(new BigDecimal("125.00"));
        quote.setLines(new ArrayList<>(List.of(line)));
        quote.setQuoteDate(LocalDate.of(2026, 8, 4));
        quote.setPaymentTermsDays(45);
        quote.setTaxRegime("QC");
        quote.setNotes("Retainer");
        quote.setSubtotal(new BigDecimal("250.00"));
        quote.setGstAmount(new BigDecimal("12.50"));
        quote.setQstAmount(new BigDecimal("24.94"));
        quote.setTotalAmount(new BigDecimal("287.44"));
        Invoice invoice = new Invoice();
        invoice.setId(41L);
        invoice.setStatus(InvoiceStatus.DRAFT);
        when(quoteRepository.findLockedByIdAndCompanyId(3L, 7L)).thenReturn(Optional.of(quote));
        when(invoiceService.createInvoice(any(Invoice.class), eq("QC"))).thenReturn(invoice);
        when(invoiceRepository.findByIdAndCompanyId(41L, 7L)).thenReturn(Optional.of(invoice));
        when(quoteRepository.save(quote)).thenReturn(quote);

        Invoice converted = service.convertToInvoice(3L);

        ArgumentCaptor<Invoice> invoiceCaptor = ArgumentCaptor.forClass(Invoice.class);
        verify(invoiceService).createInvoice(invoiceCaptor.capture(), eq("QC"));
        Invoice draft = invoiceCaptor.getValue();
        assertEquals(InvoiceStatus.DRAFT, draft.getStatus());
        assertEquals(quote.getCustomer(), draft.getCustomer());
        assertEquals(LocalDate.of(2026, 8, 4), draft.getInvoiceDate());
        assertEquals(LocalDate.of(2026, 9, 18), draft.getDueDate());
        assertEquals("Retainer", draft.getNotes());
        assertEquals(1, draft.getLineItems().size());
        assertEquals("Consulting", draft.getLineItems().getFirst().getDescription());
        assertEquals(new BigDecimal("2.00"), draft.getLineItems().getFirst().getQuantity());
        verify(invoiceService).applyQuoteTaxSnapshot(41L, quote);
        assertEquals(SalesQuoteStatus.CONVERTED, quote.getStatus());
        assertSame(converted, invoice);
        assertSame(invoice, quote.getConvertedInvoice());
        assertThrows(IllegalStateException.class, () -> service.convertToInvoice(3L));
        verify(invoiceService, times(1)).createInvoice(any(Invoice.class), eq("QC"));
    }

    @Test
    void expiredQuoteCannotBeAcceptedAndNoConversionOccurs() {
        SalesQuote quote = quote(SalesQuoteStatus.DRAFT);
        quote.setValidUntil(LocalDate.now().minusDays(1));
        when(quoteRepository.findLockedByIdAndCompanyId(3L, 7L)).thenReturn(Optional.of(quote));
        when(quoteRepository.save(quote)).thenReturn(quote);

        assertEquals(SalesQuoteStatus.EXPIRED, service.accept(3L).getStatus());
        verifyNoInteractions(invoiceService, invoiceRepository);
    }

    @Test
    void quoteCreationRejectsInvalidDatesTermsAndCrossCompanyCustomer() {
        when(customerRepository.findByIdAndCompanyId(9L, 7L)).thenReturn(Optional.of(customer()));
        assertThrows(IllegalArgumentException.class, () -> service.create(9L, null,
                LocalDate.now(), LocalDate.now().minusDays(1), 30, null, null,
                List.of("Service"), List.of(BigDecimal.ONE), List.of(BigDecimal.TEN)));
        assertThrows(IllegalArgumentException.class, () -> service.create(9L, null,
                LocalDate.now(), LocalDate.now(), 366, null, null,
                List.of("Service"), List.of(BigDecimal.ONE), List.of(BigDecimal.TEN)));
        when(customerRepository.findByIdAndCompanyId(10L, 7L)).thenReturn(Optional.empty());
        assertThrows(IllegalArgumentException.class, () -> service.create(10L, null,
                LocalDate.now(), LocalDate.now(), 30, null, null,
                List.of("Service"), List.of(BigDecimal.ONE), List.of(BigDecimal.TEN)));
        verify(quoteRepository, never()).save(any());
    }

    private SalesQuote quote(SalesQuoteStatus status) {
        SalesQuote quote = new SalesQuote();
        quote.setId(3L);
        quote.setStatus(status);
        quote.setCustomer(customer());
        quote.setQuoteDate(LocalDate.now());
        quote.setValidUntil(LocalDate.now().plusDays(20));
        quote.setPaymentTermsDays(30);
        quote.setTotalAmount(new BigDecimal("100.00"));
        quote.setTaxLines(new ArrayList<>());
        return quote;
    }

    private Customer customer() {
        Customer customer = new Customer();
        customer.setId(9L);
        customer.setProvince("QC");
        return customer;
    }
}
