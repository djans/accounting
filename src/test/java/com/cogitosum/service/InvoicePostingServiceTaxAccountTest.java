package com.cogitosum.service;

import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.Invoice;
import com.cogitosum.entity.TaxAgency;
import com.cogitosum.entity.TaxDocumentLine;
import com.cogitosum.entity.TaxItem;
import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InvoicePostingServiceTaxAccountTest {

    @Test
    void repeatedPostingDoesNotCreateAnotherJournalForAnAlreadyPostedInvoice() {
        GeneralJournalRepository journalRepository = mock(GeneralJournalRepository.class);
        GeneralJournalService journals = mock(GeneralJournalService.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        when(companyContext.requireCompanyId()).thenReturn(1L);
        GeneralJournal existing = new GeneralJournal();
        existing.setReference("INVOICE-5");
        existing.setStatus(JournalStatus.POSTED);
        when(journalRepository.findAllByCompanyId(1L)).thenReturn(java.util.List.of(existing));

        Invoice invoice = new Invoice();
        invoice.setId(5L);
        invoice.setStatus(com.cogitosum.entity.InvoiceStatus.SENT);
        invoice.setTotalAmount(new BigDecimal("100.00"));
        invoice.setSubtotal(new BigDecimal("100.00"));
        invoice.setTaxLines(java.util.List.of());

        InvoicePostingService service = new InvoicePostingService();
        ReflectionTestUtils.setField(service, "journalRepository", journalRepository);
        ReflectionTestUtils.setField(service, "journalService", journals);
        ReflectionTestUtils.setField(service, "companyContext", companyContext);

        service.postInvoice(invoice);

        verify(journalRepository).findAllByCompanyId(1L);
        verifyNoInteractions(journals);
    }

    @Test
    void refusesPostingCustomSalesTaxWithoutAPayableAccount() {
        ChartOfAccountRepository accounts = mock(ChartOfAccountRepository.class);
        GeneralJournalService journals = mock(GeneralJournalService.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        when(companyContext.requireCompanyId()).thenReturn(1L);
        when(accounts.findByCompanyIdAndAccountNumber(1L, InvoicePostingService.AR_ACCOUNT))
                .thenReturn(Optional.of(account(1L)));
        when(accounts.findByCompanyIdAndAccountNumber(1L, InvoicePostingService.SALES_ACCOUNT))
                .thenReturn(Optional.of(account(2L)));

        Invoice invoice = new Invoice();
        invoice.setInvoiceDate(LocalDate.of(2026, 1, 1));
        invoice.setSubtotal(new BigDecimal("100.00"));
        invoice.setTotalAmount(new BigDecimal("105.00"));
        TaxAgency agency = new TaxAgency();
        agency.setCode("CUSTOM");
        TaxItem item = new TaxItem();
        item.setCode("CUSTOM-TAX");
        item.setAgency(agency);
        TaxDocumentLine line = new TaxDocumentLine();
        line.setTaxItem(item);
        line.setTaxItemCode(item.getCode());
        line.setTaxAmount(new BigDecimal("5.00"));
        invoice.setTaxLines(java.util.List.of(line));

        InvoicePostingService service = new InvoicePostingService();
        ReflectionTestUtils.setField(service, "accountRepository", accounts);
        ReflectionTestUtils.setField(service, "journalService", journals);
        ReflectionTestUtils.setField(service, "companyContext", companyContext);

        assertThrows(IllegalStateException.class, () -> service.postInvoice(invoice));
        verifyNoInteractions(journals);
    }

    private ChartOfAccount account(Long id) {
        ChartOfAccount account = new ChartOfAccount();
        account.setId(id);
        account.setAccountNumber(id.toString());
        account.setAccountName("Account " + id);
        return account;
    }
}
