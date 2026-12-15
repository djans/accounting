package com.cogitosum.service;

import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.entity.Payment;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.UserAccount;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentPostingServiceTest {

    @Mock private GeneralJournalService journalService;
    @Mock private GeneralJournalRepository journals;
    @Mock private ChartOfAccountRepository accounts;
    @Mock private CurrentCompanyContext companyContext;

    private PaymentPostingService service;

    @BeforeEach
    void setUp() {
        service = new PaymentPostingService();
        ReflectionTestUtils.setField(service, "journalService", journalService);
        ReflectionTestUtils.setField(service, "journalRepository", journals);
        ReflectionTestUtils.setField(service, "accountRepository", accounts);
        ReflectionTestUtils.setField(service, "companyContext", companyContext);
    }

    @Test
    void doesNotCreateASecondReversalWhenPaymentJournalWasAlreadyReversed() {
        when(companyContext.requireCompanyId()).thenReturn(2L);
        GeneralJournal original = journal("PAYMENT-7", JournalStatus.REVERSED);
        GeneralJournal priorReversal = journal("Reversal of JL-7", JournalStatus.POSTED);
        when(journals.findAllByCompanyId(2L)).thenReturn(List.of(original, priorReversal));
        Payment payment = new Payment();
        payment.setId(7L);

        service.reversePayment(payment, "Payment journal was already reversed");

        verifyNoInteractions(journalService);
    }

    @Test
    void postsUsingTheAuthenticatedCompanyUserAsActor() {
        UserAccount actor = new UserAccount();
        actor.setEmail("bookkeeper@example.test");
        when(companyContext.currentUser()).thenReturn(actor);
        GeneralJournal saved = new GeneralJournal();
        saved.setId(40L);
        when(journalService.createJournal(any(GeneralJournal.class))).thenReturn(saved);

        Payment payment = new Payment();
        payment.setId(7L);
        payment.setAmount(new java.math.BigDecimal("25.00"));
        payment.setPaymentDate(java.time.LocalDate.of(2026, 12, 1));
        payment.setTransactionId("TX-7");
        payment.setBankAccount(new ChartOfAccount());
        payment.setArAccount(new ChartOfAccount());

        service.postPayment(payment);

        verify(journalService).postJournal(40L, "bookkeeper@example.test");
    }

    private GeneralJournal journal(String reference, JournalStatus status) {
        GeneralJournal journal = new GeneralJournal();
        journal.setReference(reference);
        journal.setStatus(status);
        return journal;
    }
}
