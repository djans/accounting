package com.cogitosum.web;

import com.cogitosum.entity.*;
import com.cogitosum.service.PurchaseOrderService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/purchase-orders")
public class PurchaseOrderController {
    private final PurchaseOrderService service;

    public PurchaseOrderController(PurchaseOrderService service) {
        this.service = service;
    }

    @GetMapping
    public List<OrderView> list() {
        return service.findAll().stream().map(OrderView::from).toList();
    }

    @GetMapping("/{id}")
    public OrderView get(@PathVariable Long id) {
        return service.findById(id).map(OrderView::from)
                .orElseThrow(() -> new IllegalArgumentException("Purchase order not found"));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderView create(@RequestBody PurchaseOrderService.CreateRequest request) {
        return OrderView.from(service.create(request));
    }

    @PostMapping("/{id}/approve")
    public OrderView approve(@PathVariable Long id) {
        return OrderView.from(service.approve(id));
    }

    @PostMapping("/{id}/cancel")
    public OrderView cancel(@PathVariable Long id) {
        return OrderView.from(service.cancel(id));
    }

    @PostMapping("/{id}/receipts")
    @ResponseStatus(HttpStatus.CREATED)
    public ReceiptView receive(@PathVariable Long id,
                               @RequestBody PurchaseOrderService.ReceiptRequest request) {
        return ReceiptView.from(service.receive(id, request));
    }

    @PostMapping("/{id}/receipts/{receiptId}/cancel")
    public ReceiptView cancelReceipt(@PathVariable Long id, @PathVariable Long receiptId) {
        return ReceiptView.from(service.cancelReceipt(id, receiptId));
    }

    @PostMapping("/{id}/bill-allocations")
    @ResponseStatus(HttpStatus.CREATED)
    public List<AllocationView> allocateBill(@PathVariable Long id, @RequestBody BillAllocationRequest request) {
        return service.allocateBill(id, request.billId(), request.lines()).stream()
                .map(AllocationView::from).toList();
    }

    public record BillAllocationRequest(Long billId,
                                        List<PurchaseOrderService.BillAllocationRequest> lines) {}

    public record OrderView(Long id, String orderNumber, Long vendorId, String vendorName, LocalDate orderDate,
                            String taxRegime, PurchaseOrderStatus status, BigDecimal subtotal,
                            BigDecimal totalTax, BigDecimal totalAmount, String notes,
                            LocalDateTime cancelledAt, List<OrderLineView> lines) {
        static OrderView from(PurchaseOrder order) {
            return new OrderView(order.getId(), order.getOrderNumber(), order.getVendor().getId(),
                    order.getVendor().getBusinessName(), order.getOrderDate(), order.getTaxRegime(),
                    order.getStatus(), order.getSubtotal(), order.getTotalTax(), order.getTotalAmount(),
                    order.getNotes(), order.getCancelledAt(), order.getLines().stream()
                    .map(OrderLineView::from).toList());
        }
    }

    public record OrderLineView(Long id, Integer lineNumber, String description, BigDecimal quantity,
                                BigDecimal unitPrice, BigDecimal lineTotal, Long expenseAccountId,
                                List<TaxLineView> taxes) {
        static OrderLineView from(PurchaseOrderLine line) {
            return new OrderLineView(line.getId(), line.getLineNumber(), line.getDescription(),
                    line.getQuantity(), line.getUnitPrice(), line.getLineTotal(),
                    line.getExpenseAccount() == null ? null : line.getExpenseAccount().getId(),
                    line.getTaxLines().stream().map(TaxLineView::from).toList());
        }
    }

    public record TaxLineView(String code, String name, BigDecimal rate, String agencyCode, String agencyName,
                              String payableAccountNumber, String itcAccountNumber, String purchaseReturnLine,
                              BigDecimal taxableBase, BigDecimal taxAmount, Long taxItemId) {
        static TaxLineView from(PurchaseOrderTaxLine line) {
            return new TaxLineView(line.getTaxItemCode(), line.getTaxItemName(), line.getTaxRate(),
                    line.getAgencyCode(), line.getAgencyName(), line.getPayableAccountNumber(),
                    line.getItcAccountNumber(), line.getPurchaseReturnLine(), line.getTaxableBase(),
                    line.getTaxAmount(), line.getTaxItem() == null ? null : line.getTaxItem().getId());
        }
    }

    public record ReceiptView(Long id, Long purchaseOrderId, LocalDate receiptDate, String reference,
                              String status, List<ReceiptLineView> lines) {
        static ReceiptView from(PurchaseOrderReceipt receipt) {
            return new ReceiptView(receipt.getId(), receipt.getPurchaseOrder().getId(),
                    receipt.getReceiptDate(), receipt.getReference(), receipt.getStatus(),
                    receipt.getLines().stream().map(line -> new ReceiptLineView(
                            line.getPurchaseOrderLine().getId(), line.getQuantity(), line.getReceivedAmount()))
                            .toList());
        }
    }

    public record ReceiptLineView(Long purchaseOrderLineId, BigDecimal quantity, BigDecimal amount) {}
    public record AllocationView(Long id, Long purchaseOrderLineId, Long billId, Long billLineId,
                                 BigDecimal quantity, BigDecimal netAmount, BigDecimal taxAmount,
                                 BigDecimal totalAmount) {
        static AllocationView from(PurchaseOrderBillAllocation allocation) {
            return new AllocationView(allocation.getId(), allocation.getPurchaseOrderLine().getId(),
                    allocation.getBill().getId(), allocation.getBillLine().getId(), allocation.getQuantity(),
                    allocation.getNetAmount(), allocation.getTaxAmount(), allocation.getTotalAmount());
        }
    }
}
