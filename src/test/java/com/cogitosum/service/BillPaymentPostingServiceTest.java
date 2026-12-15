package com.cogitosum.service;

import com.cogitosum.entity.BillPayment;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.UserAccount;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BillPaymentPostingServiceTest {

    @Mock private GeneralJournalService journalService;
    @Mock private GeneralJournalRepository journals;
    @Mock private ChartOfAccountRepository accounts;
    @Mock private CurrentCompanyContext companyContext;

    @Test
    void postsUsingTheAuthenticatedCompanyUserAsActor() {
        BillPaymentPostingService service = new BillPaymentPostingService();
        ReflectionTestUtils.setField(service, "journalService", journalService);
        ReflectionTestUtils.setField(service, "journalRepository", journals);
        ReflectionTestUtils.setField(service, "accountRepository", accounts);
        ReflectionTestUtils.setField(service, "companyContext", companyContext);

        UserAccount actor = new UserAccount();
        actor.setEmail("bookkeeper@example.test");
        when(companyContext.requireCompanyId()).thenReturn(2L);
        when(companyContext.currentUser()).thenReturn(actor);
        when(accounts.findByCompanyIdAndAccountNumber(2L, BillPaymentPostingService.AP_ACCOUNT))
                .thenReturn(java.util.Optional.of(new ChartOfAccount()));
        GeneralJournal saved = new GeneralJournal();
        saved.setId(40L);
        when(journalService.createJournal(any(GeneralJournal.class))).thenReturn(saved);

        BillPayment payment = new BillPayment();
        payment.setId(7L);
        payment.setAmount(new BigDecimal("25.00"));
        payment.setPaymentDate(LocalDate.of(2026, 12, 1));
        payment.setTransactionId("TX-7");
        payment.setBankAccount(new ChartOfAccount());

        service.postPayment(payment);

        verify(journalService).postJournal(40L, "bookkeeper@example.test");
    }
}
