package com.cogitosum.service;

import com.cogitosum.repository.BillRepository;
import com.cogitosum.repository.CompanyRepository;
import com.cogitosum.repository.DocumentAttachmentContentRepository;
import com.cogitosum.repository.DocumentAttachmentRepository;
import com.cogitosum.repository.InvoiceRepository;
import com.cogitosum.entity.Bill;
import com.cogitosum.entity.Company;
import com.cogitosum.entity.DocumentAttachment;
import com.cogitosum.entity.DocumentAttachmentContent;
import com.cogitosum.entity.Invoice;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.util.Optional;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DocumentAttachmentServiceTest {

    @Test
    void rejectsDeclaredContentTypeThatDoesNotMatchSignatureBeforeAnyMutation() {
        DocumentAttachmentService service = service();
        MockMultipartFile fakePdf = new MockMultipartFile("file", "statement.pdf", "application/pdf",
                new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});

        assertThrows(IllegalArgumentException.class, () -> service.addInvoiceAttachment(1L, fakePdf));
    }

    @Test
    void rejectsEmptyUnsupportedAndOversizedAttachmentsBeforeAnyMutation() {
        DocumentAttachmentRepository attachments = mock(DocumentAttachmentRepository.class);
        DocumentAttachmentContentRepository contents = mock(DocumentAttachmentContentRepository.class);
        DocumentAttachmentService service = new DocumentAttachmentService(attachments, contents,
                mock(InvoiceRepository.class), mock(BillRepository.class),
                mock(CompanyRepository.class), mock(CurrentCompanyContext.class),
                mock(DocumentAuditService.class), 8L, 100L, 10L);

        assertThrows(IllegalArgumentException.class, () -> service.addInvoiceAttachment(1L,
                new MockMultipartFile("file", "empty.pdf", "application/pdf", new byte[0])));
        assertThrows(IllegalArgumentException.class, () -> service.addInvoiceAttachment(1L,
                new MockMultipartFile("file", "script.pdf", "application/pdf", "not a pdf".getBytes())));
        assertThrows(IllegalArgumentException.class, () -> service.addInvoiceAttachment(1L,
                new MockMultipartFile("file", "large.pdf", "application/pdf",
                        new byte[]{'%', 'P', 'D', 'F', '-', '1', '2', '3', '4'})));

        verifyNoInteractions(attachments, contents);
    }

    @Test
    void normalizesPathAndForcesTheDetectedExtension() {
        assertEquals("invoice_.jpg", DocumentAttachmentService.normalizedFilename(
                "..\\invoices\\invoice?.exe", ".jpg"));
    }

    @Test
    void billAttachmentUploadUsesCurrentCompanyAndStoresValidatedContent() throws IOException {
        DocumentAttachmentRepository attachments = mock(DocumentAttachmentRepository.class);
        DocumentAttachmentContentRepository contents = mock(DocumentAttachmentContentRepository.class);
        BillRepository bills = mock(BillRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        Company company = new Company();
        company.setId(5L);
        Bill bill = new Bill();
        bill.setCompany(company);
        CompanyRepository companies = mock(CompanyRepository.class);
        when(companyContext.requireCompanyId()).thenReturn(5L);
        when(companyContext.requireCompany()).thenReturn(company);
        when(companies.findLockedById(5L)).thenReturn(Optional.of(company));
        when(bills.findByIdAndCompanyId(8L, 5L)).thenReturn(Optional.of(bill));
        when(attachments.countByCompanyId(5L)).thenReturn(0L);
        when(attachments.sumContentLengthByCompanyId(5L)).thenReturn(0L);
        when(attachments.save(any(DocumentAttachment.class))).thenAnswer(invocation -> invocation.getArgument(0));
        DocumentAuditService auditService = mock(DocumentAuditService.class);
        DocumentAttachmentService service = new DocumentAttachmentService(attachments, contents,
                mock(InvoiceRepository.class), bills, companies, companyContext, auditService,
                1_000_000L, 1_000_000L, 10L);
        MockMultipartFile pdf = new MockMultipartFile("file", "invoice.pdf", "application/pdf",
                validPdf());

        service.addBillAttachment(8L, pdf);

        verify(bills).findByIdAndCompanyId(8L, 5L);
        verify(attachments).save(argThat(item -> item.getCompany().getId().equals(5L)
                && item.getBill() == bill && "application/pdf".equals(item.getContentType())
                && item.getContentSha256() != null));
        verify(contents).save(any());
        verify(auditService).record(any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void attachmentDownloadDoesNotCrossCompanyBoundary() {
        DocumentAttachmentRepository attachments = mock(DocumentAttachmentRepository.class);
        DocumentAttachmentContentRepository contents = mock(DocumentAttachmentContentRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        CompanyRepository companies = mock(CompanyRepository.class);
        DocumentAuditService auditService = mock(DocumentAuditService.class);
        when(companyContext.requireCompanyId()).thenReturn(6L);
        when(attachments.findByIdAndCompanyIdAndBillId(9L, 6L, 8L)).thenReturn(Optional.empty());
        DocumentAttachmentService service = new DocumentAttachmentService(attachments, contents,
                mock(InvoiceRepository.class), mock(BillRepository.class), companies, companyContext,
                auditService, 100L, 1_000L, 10L);

        assertTrue(service.billAttachment(8L, 9L).isEmpty());
        verifyNoInteractions(contents);
        verify(attachments).findByIdAndCompanyIdAndBillId(9L, 6L, 8L);
    }

    @Test
    void refusesToDownloadAttachmentWhenStoredContentFailsIntegrityCheck() {
        DocumentAttachmentRepository attachments = mock(DocumentAttachmentRepository.class);
        DocumentAttachmentContentRepository contents = mock(DocumentAttachmentContentRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        DocumentAuditService auditService = mock(DocumentAuditService.class);
        Company company = new Company();
        company.setId(5L);
        DocumentAttachment attachment = new DocumentAttachment();
        attachment.setId(9L);
        attachment.setCompany(company);
        attachment.setContentSha256("0".repeat(64));
        DocumentAttachmentContent content = new DocumentAttachmentContent();
        content.setContent("tampered".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        when(companyContext.requireCompanyId()).thenReturn(5L);
        when(attachments.findByIdAndCompanyIdAndBillId(9L, 5L, 8L)).thenReturn(Optional.of(attachment));
        when(contents.findById(9L)).thenReturn(Optional.of(content));
        DocumentAttachmentService service = new DocumentAttachmentService(attachments, contents,
                mock(InvoiceRepository.class), mock(BillRepository.class), mock(CompanyRepository.class),
                companyContext, auditService, 100L, 1_000L, 10L);

        assertThrows(IllegalStateException.class, () -> service.billAttachment(8L, 9L));

        verifyNoInteractions(auditService);
    }

    private DocumentAttachmentService service() {
        return new DocumentAttachmentService(
                mock(DocumentAttachmentRepository.class),
                mock(DocumentAttachmentContentRepository.class),
                mock(InvoiceRepository.class),
                mock(BillRepository.class),
                mock(CompanyRepository.class),
                mock(CurrentCompanyContext.class),
                mock(DocumentAuditService.class),
                10_485_760L, 1_000_000_000L, 1_000L);
    }

    @Test
    void refusesDeletingAnIssuedInvoiceAttachmentAndRecordsNoDeletion() {
        DocumentAttachmentRepository attachments = mock(DocumentAttachmentRepository.class);
        CurrentCompanyContext companyContext = mock(CurrentCompanyContext.class);
        DocumentAuditService auditService = mock(DocumentAuditService.class);
        Company company = new Company();
        company.setId(5L);
        Invoice invoice = new Invoice();
        invoice.setId(8L);
        invoice.setStatus(com.cogitosum.entity.InvoiceStatus.SENT);
        InvoiceRepository invoices = mock(InvoiceRepository.class);
        DocumentAttachment attachment = new DocumentAttachment();
        attachment.setCompany(company);
        attachment.setInvoice(invoice);
        when(companyContext.requireCompanyId()).thenReturn(5L);
        when(attachments.findByIdAndCompanyIdAndInvoiceId(9L, 5L, 8L))
                .thenReturn(Optional.of(attachment));
        when(invoices.findLockedByIdAndCompanyId(8L, 5L)).thenReturn(Optional.of(invoice));
        DocumentAttachmentService service = new DocumentAttachmentService(attachments,
                mock(DocumentAttachmentContentRepository.class), invoices,
                mock(BillRepository.class), mock(CompanyRepository.class), companyContext,
                auditService, 100L, 1_000L, 10L);

        assertThrows(IllegalStateException.class, () -> service.deleteInvoiceAttachment(8L, 9L));

        verify(attachments, never()).delete(any(DocumentAttachment.class));
        verify(invoices).findLockedByIdAndCompanyId(8L, 5L);
        verifyNoInteractions(auditService);
    }

    private byte[] validPdf() throws IOException {
        try (PDDocument document = new PDDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.save(output);
            return output.toByteArray();
        }
    }
}
