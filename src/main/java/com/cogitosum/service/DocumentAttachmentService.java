package com.cogitosum.service;

import com.cogitosum.entity.Bill;
import com.cogitosum.entity.BillStatus;
import com.cogitosum.entity.DocumentAuditEventType;
import com.cogitosum.entity.DocumentAttachment;
import com.cogitosum.entity.DocumentAttachmentContent;
import com.cogitosum.entity.Invoice;
import com.cogitosum.entity.InvoiceStatus;
import com.cogitosum.repository.BillRepository;
import com.cogitosum.repository.CompanyRepository;
import com.cogitosum.repository.DocumentAttachmentContentRepository;
import com.cogitosum.repository.DocumentAttachmentRepository;
import com.cogitosum.repository.InvoiceRepository;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;

@Service
public class DocumentAttachmentService {

    private static final String PDF = "application/pdf";
    private static final String JPEG = "image/jpeg";
    private static final String PNG = "image/png";

    private final DocumentAttachmentRepository attachmentRepository;
    private final DocumentAttachmentContentRepository contentRepository;
    private final InvoiceRepository invoiceRepository;
    private final BillRepository billRepository;
    private final CompanyRepository companyRepository;
    private final CurrentCompanyContext companyContext;
    private final DocumentAuditService auditService;
    private final long maxSize;
    private final long maxCompanySize;
    private final long maxCompanyFiles;

    public DocumentAttachmentService(DocumentAttachmentRepository attachmentRepository,
                                     DocumentAttachmentContentRepository contentRepository,
                                     InvoiceRepository invoiceRepository,
                                     BillRepository billRepository,
                                     CompanyRepository companyRepository,
                                     CurrentCompanyContext companyContext,
                                     DocumentAuditService auditService,
                                     @Value("${app.attachments.max-size:10485760}") long maxSize,
                                     @Value("${app.attachments.max-company-size:1073741824}") long maxCompanySize,
                                     @Value("${app.attachments.max-company-files:1000}") long maxCompanyFiles) {
        this.attachmentRepository = attachmentRepository;
        this.contentRepository = contentRepository;
        this.invoiceRepository = invoiceRepository;
        this.billRepository = billRepository;
        this.companyRepository = companyRepository;
        this.companyContext = companyContext;
        this.auditService = auditService;
        this.maxSize = maxSize;
        this.maxCompanySize = maxCompanySize;
        this.maxCompanyFiles = maxCompanyFiles;
    }

    @Transactional
    public DocumentAttachment addInvoiceAttachment(Long invoiceId, MultipartFile file) {
        ValidatedUpload upload = validate(file);
        Long companyId = companyContext.requireCompanyId();
        Invoice invoice = invoiceRepository.findByIdAndCompanyId(invoiceId, companyId)
                .orElseThrow(() -> new IllegalArgumentException("Invoice not found"));
        requireStorageCapacity(companyId, upload.content().length);
        return save(companyContext.requireCompany(), invoice, null, upload);
    }

    @Transactional
    public DocumentAttachment addBillAttachment(Long billId, MultipartFile file) {
        ValidatedUpload upload = validate(file);
        Long companyId = companyContext.requireCompanyId();
        Bill bill = billRepository.findByIdAndCompanyId(billId, companyId)
                .orElseThrow(() -> new IllegalArgumentException("Bill not found"));
        requireStorageCapacity(companyId, upload.content().length);
        return save(companyContext.requireCompany(), null, bill, upload);
    }

    @Transactional(readOnly = true)
    public List<DocumentAttachment> listInvoiceAttachments(Long invoiceId) {
        Long companyId = companyContext.requireCompanyId();
        requireInvoice(invoiceId, companyId);
        return attachmentRepository.findAllByCompanyIdAndInvoiceIdOrderByCreatedAtDesc(companyId, invoiceId);
    }

    @Transactional(readOnly = true)
    public List<DocumentAttachment> listBillAttachments(Long billId) {
        Long companyId = companyContext.requireCompanyId();
        requireBill(billId, companyId);
        return attachmentRepository.findAllByCompanyIdAndBillIdOrderByCreatedAtDesc(companyId, billId);
    }

    @Transactional
    public Optional<AttachmentDownload> invoiceAttachment(Long invoiceId, Long attachmentId) {
        return attachmentDownload(attachmentRepository.findByIdAndCompanyIdAndInvoiceId(
                attachmentId, companyContext.requireCompanyId(), invoiceId));
    }

    @Transactional
    public Optional<AttachmentDownload> billAttachment(Long billId, Long attachmentId) {
        return attachmentDownload(attachmentRepository.findByIdAndCompanyIdAndBillId(
                attachmentId, companyContext.requireCompanyId(), billId));
    }

    @Transactional
    public boolean deleteInvoiceAttachment(Long invoiceId, Long attachmentId) {
        Long companyId = companyContext.requireCompanyId();
        Optional<Invoice> invoice = invoiceRepository.findLockedByIdAndCompanyId(invoiceId, companyId);
        if (invoice.isEmpty()) {
            return false;
        }
        return delete(attachmentRepository.findByIdAndCompanyIdAndInvoiceId(
                attachmentId, companyId, invoiceId), invoice.get().getStatus() != InvoiceStatus.DRAFT);
    }

    @Transactional
    public boolean deleteBillAttachment(Long billId, Long attachmentId) {
        Long companyId = companyContext.requireCompanyId();
        Optional<Bill> bill = billRepository.findLockedByIdAndCompanyId(billId, companyId);
        if (bill.isEmpty()) {
            return false;
        }
        return delete(attachmentRepository.findByIdAndCompanyIdAndBillId(
                attachmentId, companyId, billId), bill.get().getStatus() != BillStatus.DRAFT);
    }

    private DocumentAttachment save(com.cogitosum.entity.Company company, Invoice invoice, Bill bill,
                                    ValidatedUpload upload) {
        DocumentAttachment attachment = new DocumentAttachment();
        attachment.setCompany(company);
        attachment.setInvoice(invoice);
        attachment.setBill(bill);
        attachment.setFilename(normalizedFilename(upload.originalFilename(), upload.extension()));
        attachment.setContentType(upload.contentType());
        attachment.setContentLength(upload.content().length);
        attachment.setContentSha256(upload.sha256());

        DocumentAttachmentContent content = new DocumentAttachmentContent();
        content.setContent(upload.content());
        DocumentAttachment saved = attachmentRepository.save(attachment);
        content.setAttachment(saved);
        contentRepository.save(content);
        auditService.record(company, DocumentAuditEventType.ATTACHMENT_UPLOADED, "ATTACHMENT",
                saved.getId(), invoice == null ? null : invoice.getId(), bill == null ? null : bill.getId(),
                saved.getFilename(), saved.getContentType(), saved.getContentLength(), saved.getContentSha256());
        return saved;
    }

    private Optional<AttachmentDownload> attachmentDownload(Optional<DocumentAttachment> attachment) {
        return attachment.map(item -> {
            companyContext.requireCurrentCompany(item);
            byte[] content = contentRepository.findById(item.getId())
                    .map(DocumentAttachmentContent::getContent)
                    .orElseThrow(() -> new IllegalStateException("Attachment content is unavailable"));
            if (!sha256(content).equals(item.getContentSha256())) {
                throw new IllegalStateException("Attachment content failed its integrity check");
            }
            auditService.record(item.getCompany(), DocumentAuditEventType.ATTACHMENT_DOWNLOADED, "ATTACHMENT",
                    item.getId(), item.getInvoice() == null ? null : item.getInvoice().getId(),
                    item.getBill() == null ? null : item.getBill().getId(),
                    item.getFilename(), item.getContentType(), item.getContentLength(), item.getContentSha256());
            return new AttachmentDownload(item.getFilename(), item.getContentType(), content);
        });
    }

    private boolean delete(Optional<DocumentAttachment> attachment, boolean parentIssuedOrPosted) {
        if (attachment.isEmpty()) {
            return false;
        }
        companyContext.requireCurrentCompany(attachment.get());
        DocumentAttachment item = attachment.get();
        if (parentIssuedOrPosted) {
            throw new IllegalStateException("Supporting documents cannot be deleted after issue or posting");
        }
        auditService.record(item.getCompany(), DocumentAuditEventType.ATTACHMENT_DELETED, "ATTACHMENT",
                item.getId(), item.getInvoice() == null ? null : item.getInvoice().getId(),
                item.getBill() == null ? null : item.getBill().getId(),
                item.getFilename(), item.getContentType(), item.getContentLength(), item.getContentSha256());
        attachmentRepository.delete(attachment.get());
        return true;
    }

    private void requireStorageCapacity(Long companyId, long uploadLength) {
        companyRepository.findLockedById(companyId)
                .orElseThrow(() -> new IllegalArgumentException("Company not found"));
        if (attachmentRepository.countByCompanyId(companyId) >= maxCompanyFiles) {
            throw new IllegalArgumentException("Company attachment count limit reached");
        }
        Long total = attachmentRepository.sumContentLengthByCompanyId(companyId);
        long storedBytes = total == null ? 0 : total;
        if (uploadLength > maxCompanySize - storedBytes) {
            throw new IllegalArgumentException("Company attachment storage limit reached");
        }
    }

    private void requireInvoice(Long invoiceId, Long companyId) {
        if (invoiceRepository.findByIdAndCompanyId(invoiceId, companyId).isEmpty()) {
            throw new IllegalArgumentException("Invoice not found");
        }
    }

    private void requireBill(Long billId, Long companyId) {
        if (billRepository.findByIdAndCompanyId(billId, companyId).isEmpty()) {
            throw new IllegalArgumentException("Bill not found");
        }
    }

    private ValidatedUpload validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Select a PDF, JPEG, or PNG attachment");
        }
        if (file.getSize() > maxSize) {
            throw new IllegalArgumentException("Attachment exceeds the maximum allowed size");
        }

        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not read the uploaded attachment", e);
        }
        if (content.length == 0 || content.length > maxSize) {
            throw new IllegalArgumentException("Attachment exceeds the maximum allowed size");
        }

        String detectedType = detectType(content);
        String declaredType = file.getContentType() == null ? "" : file.getContentType()
                .toLowerCase(Locale.ROOT).trim();
        if (!detectedType.equals(declaredType)) {
            throw new IllegalArgumentException("Attachment content type does not match its file signature");
        }
        return new ValidatedUpload(content, detectedType, file.getOriginalFilename(), extensionFor(detectedType),
                sha256(content));
    }

    private String detectType(byte[] content) {
        String contentType;
        if (startsWith(content, new byte[] {'%', 'P', 'D', 'F', '-'})) {
            contentType = PDF;
            validatePdf(content);
        } else if (startsWith(content, new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF})) {
            contentType = JPEG;
            validateImage(content);
        } else if (startsWith(content, new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'})) {
            contentType = PNG;
            validateImage(content);
        } else {
            throw new IllegalArgumentException("Only PDF, JPEG, and PNG attachments are allowed");
        }
        return contentType;
    }

    private void validatePdf(byte[] content) {
        try (PDDocument document = Loader.loadPDF(content)) {
            if (document.isEncrypted() || document.getNumberOfPages() == 0) {
                throw new IllegalArgumentException("PDF attachments must be readable and contain at least one page");
            }
        } catch (IOException exception) {
            throw new IllegalArgumentException("PDF attachment is invalid or unreadable", exception);
        }
    }

    private void validateImage(byte[] content) {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(content))) {
            if (input == null) {
                throw new IllegalArgumentException("Image attachment is invalid or unreadable");
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new IllegalArgumentException("Image attachment is invalid or unreadable");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > 10_000_000L) {
                    throw new IllegalArgumentException("Image attachment dimensions exceed the allowed limit");
                }
                BufferedImage image = reader.read(0);
                if (image == null) {
                    throw new IllegalArgumentException("Image attachment is invalid or unreadable");
                }
            } finally {
                reader.dispose();
            }
        } catch (IOException exception) {
            throw new IllegalArgumentException("Image attachment is invalid or unreadable", exception);
        }
    }

    private String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private boolean startsWith(byte[] content, byte[] signature) {
        if (content.length < signature.length) {
            return false;
        }
        for (int i = 0; i < signature.length; i++) {
            if (content[i] != signature[i]) {
                return false;
            }
        }
        return true;
    }

    static String normalizedFilename(String originalFilename, String extension) {
        String filename = originalFilename == null ? "" : originalFilename.replace('\\', '/');
        filename = filename.substring(filename.lastIndexOf('/') + 1);
        filename = Normalizer.normalize(filename, Normalizer.Form.NFKC)
                .replaceAll("[\\p{Cntrl}]", " ")
                .replaceAll("[^A-Za-z0-9._ -]", "_")
                .replaceAll("\\s+", " ")
                .trim();
        int lastDot = filename.lastIndexOf('.');
        String basename = lastDot > 0 ? filename.substring(0, lastDot) : filename;
        basename = basename.replaceAll("^[. ]+|[. ]+$", "");
        if (basename.isBlank()) {
            basename = "attachment";
        }
        return basename.substring(0, Math.min(basename.length(), 240 - extension.length())) + extension;
    }

    private String extensionFor(String contentType) {
        return switch (contentType) {
            case PDF -> ".pdf";
            case JPEG -> ".jpg";
            case PNG -> ".png";
            default -> throw new IllegalArgumentException("Unsupported attachment type");
        };
    }

    public record AttachmentDownload(String filename, String contentType, byte[] content) {
    }

    private record ValidatedUpload(byte[] content, String contentType, String originalFilename, String extension,
                                   String sha256) {
    }
}
