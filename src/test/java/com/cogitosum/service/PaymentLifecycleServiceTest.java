package com.cogitosum.service;

import com.cogitosum.entity.Invoice;
import com.cogitosum.entity.InvoiceStatus;
import com.cogitosum.entity.AccountCategory;
import com.cogitosum.entity.AccountType;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.Company;
import com.cogitosum.entity.Payment;
import com.cogitosum.entity.PaymentStatus;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.CreditNoteRepository;
import com.cogitosum.repository.CreditNoteRefundRepository;
import com.cogitosum.repository.CreditNoteAllocationRepository;
import com.cogitosum.repository.InvoiceRepository;
import com.cogitosum.repository.PaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentLifecycleServiceTest {

    @Mock private PaymentRepository payments;
    @Mock private InvoiceRepository invoices;
    @Mock private PaymentPostingService postings;
    @Mock private ChartOfAccountRepository accounts;
    @Mock private CreditNoteRepository creditNotes;
    @Mock private CreditNoteRefundRepository creditNoteRefunds;
    @Mock private CreditNoteAllocationRepository creditNoteAllocations;
    @Mock private CurrentCompanyContext companyContext;

    private PaymentService service;

    @BeforeEach
    void setUp() {
        service = new PaymentService();
        ReflectionTestUtils.setField(service, "paymentRepository", payments);
        ReflectionTestUtils.setField(service, "invoiceRepository", invoices);
        ReflectionTestUtils.setField(service, "paymentPostingService", postings);
        ReflectionTestUtils.setField(service, "accountRepository", accounts);
        ReflectionTestUtils.setField(service, "creditNoteRepository", creditNotes);
        ReflectionTestUtils.setField(service, "creditNoteRefundRepository", creditNoteRefunds);
        ReflectionTestUtils.setField(service, "creditNoteAllocationRepository", creditNoteAllocations);
        ReflectionTestUtils.setField(service, "companyContext", companyContext);
        when(companyContext.requireCompanyId()).thenReturn(2L);
    }

    @Test
    void refundRecalculatesInvoiceBalanceAndReopensFullyUnpaidInvoice() {
        Invoice invoice = invoice("100.00", "100.00", InvoiceStatus.PAID);
        Payment payment = payment(invoice, "100.00", PaymentStatus.COMPLETED);
        when(payments.findByIdAndCompanyId(7L, 2L)).thenReturn(Optional.of(payment));
        when(payments.save(payment)).thenReturn(payment);
        when(payments.findByCompanyIdAndInvoiceId(2L, 10L)).thenReturn(List.of(payment));
        when(invoices.findLockedByIdAndCompanyId(10L, 2L)).thenReturn(Optional.of(invoice));
        when(invoices.save(invoice)).thenReturn(invoice);

        Payment refunded = service.refundPayment(7L, "Payment journal was already reversed");

        assertEquals(PaymentStatus.REFUNDED, refunded.getStatus());
        assertEquals(BigDecimal.ZERO, invoice.getPaidAmount());
        assertEquals(InvoiceStatus.SENT, invoice.getStatus());
        verify(postings).reversePayment(payment, "Payment journal was already reversed");
    }

    @Test
    void completingPaymentRecalculatesFromPaymentsInsteadOfAddingItsAmountAgain() {
        Invoice invoice = invoice("100.00", "200.00", InvoiceStatus.PAID);
        Payment payment = payment(invoice, "100.00", PaymentStatus.PENDING);
        when(payments.findByIdAndCompanyId(7L, 2L)).thenReturn(Optional.of(payment));
        when(payments.save(payment)).thenReturn(payment);
        when(payments.findByCompanyIdAndInvoiceId(2L, 10L)).thenReturn(List.of(payment));
        when(invoices.findLockedByIdAndCompanyId(10L, 2L)).thenReturn(Optional.of(invoice));
        when(invoices.save(invoice)).thenReturn(invoice);

        service.markPaymentAsCompleted(7L);

        assertEquals(PaymentStatus.COMPLETED, payment.getStatus());
        assertEquals(new BigDecimal("100.00"), invoice.getPaidAmount());
        assertEquals(InvoiceStatus.PAID, invoice.getStatus());
    }

    @Test
    void completingPaymentPreservesImportedOpeningPaidAmount() {
        Invoice invoice = invoice("100.00", "60.00", InvoiceStatus.PARTIALLY_PAID);
        invoice.setOpeningPaidAmount(new BigDecimal("60.00"));
        Payment payment = payment(invoice, "25.00", PaymentStatus.PENDING);
        when(payments.findByIdAndCompanyId(7L, 2L)).thenReturn(Optional.of(payment));
        when(payments.save(payment)).thenReturn(payment);
        when(payments.findByCompanyIdAndInvoiceId(2L, 10L)).thenReturn(List.of(payment));
        when(invoices.findLockedByIdAndCompanyId(10L, 2L)).thenReturn(Optional.of(invoice));
        when(invoices.save(invoice)).thenReturn(invoice);

        service.markPaymentAsCompleted(7L);

        assertEquals(new BigDecimal("85.00"), invoice.getPaidAmount());
        assertEquals(InvoiceStatus.PARTIALLY_PAID, invoice.getStatus());
    }

    @Test
    void recordingPaymentRequiresAnActiveBankAndForcesPendingStatus() {
        Invoice invoice = invoice("100.00", "0.00", InvoiceStatus.SENT);
        Payment payment = payment(invoice, "40.00", PaymentStatus.REFUNDED);
        ChartOfAccount bank = bank();
        ChartOfAccount ar = arAccount();
        payment.setBankAccount(bank);
        payment.setArAccount(ar);
        when(companyContext.requireCompany()).thenReturn(new Company());
        when(invoices.findLockedByIdAndCompanyId(10L, 2L)).thenReturn(Optional.of(invoice));
        when(accounts.findByIdAndCompanyId(33L, 2L)).thenReturn(Optional.of(bank));
        when(accounts.findByIdAndCompanyId(34L, 2L)).thenReturn(Optional.of(ar));
        when(payments.save(payment)).thenReturn(payment);
        when(payments.findByCompanyIdAndInvoiceId(2L, 10L)).thenReturn(List.of(payment));
        when(invoices.save(invoice)).thenReturn(invoice);

        Payment recorded = service.recordPayment(payment);

        assertEquals(PaymentStatus.PENDING, recorded.getStatus());
        assertEquals(new BigDecimal("40.00"), invoice.getPaidAmount());
        verify(postings).postPayment(payment);
    }

    @Test
    void recordingPaymentRejectsMissingInactiveOrNonBankAccountsBeforeSaving() {
        Invoice invoice = invoice("100.00", "0.00", InvoiceStatus.SENT);
        Payment payment = payment(invoice, "40.00", PaymentStatus.PENDING);
        when(invoices.findLockedByIdAndCompanyId(10L, 2L)).thenReturn(Optional.of(invoice));

        assertThrows(IllegalArgumentException.class, () -> service.recordPayment(payment));
        verify(payments, never()).save(any(Payment.class));

        ChartOfAccount inactiveBank = bank();
        inactiveBank.setActive(false);
        payment.setBankAccount(inactiveBank);
        when(accounts.findByIdAndCompanyId(33L, 2L)).thenReturn(Optional.of(inactiveBank));
        assertThrows(IllegalArgumentException.class, () -> service.recordPayment(payment));

        ChartOfAccount wrongCategory = bank();
        wrongCategory.setCategory(AccountCategory.OTHER_CURRENT_ASSET);
        payment.setBankAccount(wrongCategory);
        when(accounts.findByIdAndCompanyId(33L, 2L)).thenReturn(Optional.of(wrongCategory));
        assertThrows(IllegalArgumentException.class, () -> service.recordPayment(payment));
        verify(payments, never()).save(any(Payment.class));
        verify(postings, never()).postPayment(any(Payment.class));
    }

    @Test
    void recordingPaymentRejectsAnInvalidAccountsReceivableAccount() {
        Invoice invoice = invoice("100.00", "0.00", InvoiceStatus.SENT);
        Payment payment = payment(invoice, "40.00", PaymentStatus.PENDING);
        ChartOfAccount bank = bank();
        ChartOfAccount wrongAr = bank();
        wrongAr.setId(34L);
        payment.setBankAccount(bank);
        payment.setArAccount(wrongAr);
        when(invoices.findLockedByIdAndCompanyId(10L, 2L)).thenReturn(Optional.of(invoice));
        when(accounts.findByIdAndCompanyId(33L, 2L)).thenReturn(Optional.of(bank));
        when(accounts.findByIdAndCompanyId(34L, 2L)).thenReturn(Optional.of(wrongAr));

        assertThrows(IllegalArgumentException.class, () -> service.recordPayment(payment));

        verify(payments, never()).save(any(Payment.class));
        verify(postings, never()).postPayment(any(Payment.class));
    }

    @Test
    void deletingPaymentKeepsCancelledSourceRecordAndReopensInvoiceBalance() {
        Invoice invoice = invoice("100.00", "100.00", InvoiceStatus.PAID);
        Payment payment = payment(invoice, "100.00", PaymentStatus.COMPLETED);
        when(payments.findByIdAndCompanyId(7L, 2L)).thenReturn(Optional.of(payment));
        when(payments.findByCompanyIdAndInvoiceId(2L, 10L)).thenReturn(List.of(payment));
        when(invoices.findLockedByIdAndCompanyId(10L, 2L)).thenReturn(Optional.of(invoice));
        when(payments.save(payment)).thenReturn(payment);
        when(invoices.save(invoice)).thenReturn(invoice);

        service.deletePayment(7L);

        assertEquals(PaymentStatus.CANCELLED, payment.getStatus());
        assertEquals(BigDecimal.ZERO, invoice.getPaidAmount());
        assertEquals(InvoiceStatus.SENT, invoice.getStatus());
        verify(payments).save(payment);
        verify(payments, never()).delete(payment);
        verify(postings).reversePayment(payment, "Payment deleted");
    }

    private Invoice invoice(String total, String paid, InvoiceStatus status) {
        Invoice invoice = new Invoice();
        invoice.setId(10L);
        invoice.setTotalAmount(new BigDecimal(total));
        invoice.setPaidAmount(new BigDecimal(paid));
        invoice.setStatus(status);
        invoice.setDueDate(LocalDate.now().plusDays(30));
        return invoice;
    }

    private Payment payment(Invoice invoice, String amount, PaymentStatus status) {
        Payment payment = new Payment();
        payment.setId(7L);
        payment.setInvoice(invoice);
        payment.setAmount(new BigDecimal(amount));
        payment.setStatus(status);
        payment.setTransactionId("TXN-7");
        return payment;
    }

    private ChartOfAccount bank() {
        ChartOfAccount bank = new ChartOfAccount();
        bank.setId(33L);
        bank.setAccountType(AccountType.ASSET);
        bank.setCategory(AccountCategory.BANK);
        bank.setActive(true);
        bank.setCurrency("CAD");
        return bank;
    }

    private ChartOfAccount arAccount() {
        ChartOfAccount account = new ChartOfAccount();
        account.setId(34L);
        account.setAccountType(AccountType.ASSET);
        account.setCategory(AccountCategory.ACCOUNTS_RECEIVABLE);
        account.setActive(true);
        account.setCurrency("CAD");
        return account;
    }
}
