package com.cogitosum.service;

import com.cogitosum.entity.Company;
import com.cogitosum.entity.DocumentAuditEvent;
import com.cogitosum.entity.DocumentAuditEventType;
import com.cogitosum.repository.DocumentAuditEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

@Service
public class DocumentAuditService {

    private final DocumentAuditEventRepository eventRepository;
    private final CurrentCompanyContext companyContext;

    public DocumentAuditService(DocumentAuditEventRepository eventRepository,
                                CurrentCompanyContext companyContext) {
        this.eventRepository = eventRepository;
        this.companyContext = companyContext;
    }

    @Transactional
    public void record(Company company, DocumentAuditEventType eventType, String targetType, Long targetId,
                       Long invoiceId, Long billId, String filename, String contentType,
                       Long contentLength, String contentSha256) {
        companyContext.requireCurrentCompany(company);
        DocumentAuditEvent event = new DocumentAuditEvent();
        event.setCompany(company);
        event.setEventType(eventType);
        event.setTargetType(targetType);
        event.setTargetId(targetId);
        event.setInvoiceId(invoiceId);
        event.setBillId(billId);
        event.setFilename(filename);
        event.setContentType(contentType);
        event.setContentLength(contentLength);
        event.setContentSha256(contentSha256);
        event.setActor(companyContext.currentUser().getEmail());
        eventRepository.save(event);
    }

    @Transactional(readOnly = true)
    public List<DocumentAuditEvent> invoiceHistory(Long invoiceId) {
        Long companyId = companyContext.requireCompanyId();
        return eventRepository.findAllByCompanyIdAndInvoiceIdOrderByOccurredAtDesc(companyId, invoiceId);
    }

    @Transactional(readOnly = true)
    public List<DocumentAuditEvent> billHistory(Long billId) {
        Long companyId = companyContext.requireCompanyId();
        return eventRepository.findAllByCompanyIdAndBillIdOrderByOccurredAtDesc(companyId, billId);
    }

    public static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
