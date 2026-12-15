package com.cogitosum.controller;

import com.cogitosum.entity.SupplierCreditNote;
import com.cogitosum.service.SupplierCreditService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/supplier-credits")
public class SupplierCreditController {
    private final SupplierCreditService service;

    public SupplierCreditController(SupplierCreditService service) {
        this.service = service;
    }

    @GetMapping
    public List<CreditView> list() {
        return service.list().stream().map(CreditView::from).toList();
    }

    @GetMapping("/{id}")
    public ResponseEntity<CreditView> get(@PathVariable Long id) {
        return service.getById(id).map(note -> ResponseEntity.ok(CreditView.from(note)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping
    public ResponseEntity<CreditView> issue(@RequestBody SupplierCreditService.CreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(CreditView.from(service.issue(request)));
    }

    @GetMapping("/{id}/available")
    public BigDecimal available(@PathVariable Long id) {
        return service.remainingCredit(id);
    }

    @PostMapping("/{id}/allocations")
    public ResponseEntity<AllocationView> allocate(@PathVariable Long id,
                                                   @RequestBody AllocationRequest request) {
        var result = service.allocate(id, request.targetBillId(), request.amount(), request.date());
        return ResponseEntity.status(HttpStatus.CREATED).body(new AllocationView(
                result.getId(), result.getCreditNote().getId(), result.getTargetBill().getId(),
                result.getAmount(), result.getAllocationDate()));
    }

    @PostMapping("/{id}/refunds")
    public ResponseEntity<RefundView> refund(@PathVariable Long id, @RequestBody RefundRequest request) {
        var result = service.refund(id, request.amount(), request.date(), request.bankAccountId(),
                request.reference(), request.reason());
        return ResponseEntity.status(HttpStatus.CREATED).body(new RefundView(result.getId(),
                result.getCreditNote().getId(), result.getAmount(), result.getRefundDate(),
                result.getReference(), result.getJournalId()));
    }

    public record AllocationRequest(Long targetBillId, BigDecimal amount, LocalDate date) { }
    public record RefundRequest(BigDecimal amount, LocalDate date, Long bankAccountId,
                               String reference, String reason) { }
    public record AllocationView(Long id, Long creditNoteId, Long targetBillId,
                                 BigDecimal amount, LocalDate date) { }
    public record RefundView(Long id, Long creditNoteId, BigDecimal amount, LocalDate date,
                             String reference, Long journalId) { }
    public record LineView(Long sourceBillLineId, String description, BigDecimal netAmount) { }
    public record TaxView(String code, String name, BigDecimal rate, String agencyCode,
                          String payableAccountNumber, String itcAccountNumber, String purchaseReturnLine,
                          BigDecimal taxableBase, BigDecimal taxAmount) { }
    public record CreditView(Long id, Long sourceBillId, String creditNumber, LocalDate date,
                             String reason, String status, BigDecimal subtotal, BigDecimal totalTax,
                             BigDecimal totalAmount, Long journalId, List<LineView> lines,
                             List<TaxView> taxLines) {
        static CreditView from(SupplierCreditNote note) {
            return new CreditView(note.getId(), note.getSourceBill().getId(), note.getCreditNumber(),
                    note.getCreditDate(), note.getReason(), note.getStatus().name(), note.getSubtotal(),
                    note.getTotalTax(), note.getTotalAmount(), note.getJournalId(),
                    note.getLines().stream().map(line -> new LineView(line.getSourceBillLine().getId(),
                            line.getDescription(), line.getNetAmount())).toList(),
                    note.getTaxLines().stream().map(line -> new TaxView(line.getTaxItemCode(),
                            line.getTaxItemName(), line.getTaxRate(), line.getAgencyCode(),
                            line.getPayableAccountNumber(), line.getItcAccountNumber(),
                            line.getPurchaseReturnLine(),
                            line.getTaxableBase(), line.getTaxAmount())).toList());
        }
    }
}
