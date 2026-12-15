package com.cogitosum.service;

import com.cogitosum.entity.Bill;
import com.cogitosum.entity.BillStatus;
import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.repository.BillRepository;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BillPostingServiceTest {

    @Test
    void doesNotPostDraftBills() {
        Bill draft = new Bill();
        draft.setStatus(BillStatus.DRAFT);
        GeneralJournalService journals = mock(GeneralJournalService.class);
        GeneralJournalRepository journalRepository = mock(GeneralJournalRepository.class);
        ChartOfAccountRepository accounts = mock(ChartOfAccountRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        BillPostingService service = new BillPostingService();
        org.springframework.test.util.ReflectionTestUtils.setField(service, "journalService", journals);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "journalRepository", journalRepository);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "accountRepository", accounts);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "companyContext", companyContext);

        service.postBill(draft);

        verifyNoInteractions(journals, journalRepository, accounts, companyContext);
    }

    @Test
    void repeatedPostingDoesNotCreateAnotherPostedJournal() {
        Bill received = new Bill();
        received.setId(15L);
        received.setStatus(BillStatus.RECEIVED);
        GeneralJournal existing = new GeneralJournal();
        existing.setStatus(JournalStatus.POSTED);
        GeneralJournalService journals = mock(GeneralJournalService.class);
        GeneralJournalRepository journalRepository = mock(GeneralJournalRepository.class);
        ChartOfAccountRepository accounts = mock(ChartOfAccountRepository.class);
        BillRepository bills = mock(BillRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        when(companyContext.requireCompanyId()).thenReturn(1L);
        when(bills.findLockedByIdAndCompanyId(15L, 1L)).thenReturn(java.util.Optional.of(received));
        when(journalRepository.findByCompanyIdAndReference(1L, "BILL-15"))
                .thenReturn(java.util.Optional.of(existing));
        BillPostingService service = new BillPostingService();
        org.springframework.test.util.ReflectionTestUtils.setField(service, "journalService", journals);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "journalRepository", journalRepository);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "accountRepository", accounts);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "billRepository", bills);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "companyContext", companyContext);

        service.postBill(received);

        verifyNoInteractions(journals, accounts);
    }
}
