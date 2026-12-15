package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.BillRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import com.cogitosum.repository.PurchaseOrderReceiptLineRepository;
import com.cogitosum.repository.VendorRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql=")
@Transactional
@WithMockUser(username = "test-admin@example.test", roles = "ADMIN")
class PurchaseOrderReceivingIntegrationTest {

    @Autowired private CurrentCompanyContext companyContext;
    @Autowired private VendorRepository vendorRepository;
    @Autowired private PurchaseOrderService purchaseOrderService;
    @Autowired private BillRepository billRepository;
    @Autowired private GeneralJournalRepository journalRepository;
    @Autowired private PurchaseOrderReceiptLineRepository receiptLineRepository;

    @Test
    void acceptsPartialReceiptsAndBillsWithoutPostingAndBlocksCumulativeOverages() {
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Company company = companyContext.requireCompany();
        Vendor vendor = vendor(suffix, company);
        vendor = vendorRepository.save(vendor);
        PurchaseOrder order = purchaseOrderService.create(new PurchaseOrderService.CreateRequest(
                vendor.getId(), "PO-" + suffix, LocalDate.now(), "QC", null,
                List.of(new PurchaseOrderService.OrderLineRequest(
                        "Ordered supplies", new BigDecimal("10.00"), new BigDecimal("10.00"), null))));
        Long orderId = order.getId();
        Long orderLineId = order.getLines().getFirst().getId();
        assertTrue(order.getTotalAmount().compareTo(new BigDecimal("100.00")) > 0);

        assertEquals(PurchaseOrderStatus.APPROVED, purchaseOrderService.approve(orderId).getStatus());
        assertEquals(PurchaseOrderStatus.APPROVED, purchaseOrderService.approve(orderId).getStatus());
        PurchaseOrderReceipt firstReceipt = purchaseOrderService.receive(orderId,
                receipt("RCV-" + suffix + "-1", orderLineId, "4.00"));
        purchaseOrderService.receive(orderId, receipt("RCV-" + suffix + "-2", orderLineId, "3.00"));
        assertEquals(0, BigDecimal.ZERO.compareTo(receiptLineRepository.receivedQuantity(
                company.getId(), orderLineId).subtract(new BigDecimal("7.00"))));
        long journalsBeforeMatching = journalRepository.findAllByCompanyId(company.getId()).size();

        Bill eightUnitBill = draftBill(company, vendor, suffix + "-A", "8.00");
        eightUnitBill = billRepository.save(eightUnitBill);
        Long eightUnitBillId = eightUnitBill.getId();
        Long eightUnitBillLineId = eightUnitBill.getLineItems().getFirst().getId();
        assertThrows(IllegalArgumentException.class, () -> purchaseOrderService.allocateBill(orderId,
                eightUnitBillId, List.of(new PurchaseOrderService.BillAllocationRequest(
                        orderLineId, eightUnitBillLineId, new BigDecimal("8.00")))));

        purchaseOrderService.receive(orderId, receipt("RCV-" + suffix + "-3", orderLineId, "3.00"));
        assertThrows(IllegalArgumentException.class, () -> purchaseOrderService.receive(orderId,
                receipt("RCV-" + suffix + "-OVER", orderLineId, "0.01")));
        List<PurchaseOrderBillAllocation> firstAllocation = purchaseOrderService.allocateBill(orderId,
                eightUnitBillId, List.of(new PurchaseOrderService.BillAllocationRequest(
                        orderLineId, eightUnitBillLineId, new BigDecimal("8.00"))));
        assertEquals(1, firstAllocation.size());
        assertEquals(orderId, firstAllocation.getFirst().getPurchaseOrder().getId());
        assertEquals(eightUnitBillId, firstAllocation.getFirst().getBill().getId());
        assertEquals(orderLineId, firstAllocation.getFirst().getPurchaseOrderLine().getId());
        assertTrue(eightUnitBill.getTaxLines().stream()
                .anyMatch(tax -> "GST".equalsIgnoreCase(tax.getTaxItemCode())));
        assertEquals(0, firstAllocation.getFirst().getTaxAmount().compareTo(eightUnitBill.getTaxLines().stream()
                .map(TaxDocumentLine::getTaxAmount).reduce(BigDecimal.ZERO, BigDecimal::add)));
        assertThrows(IllegalArgumentException.class, () -> purchaseOrderService.allocateBill(orderId,
                eightUnitBillId, List.of(new PurchaseOrderService.BillAllocationRequest(
                        orderLineId, eightUnitBillLineId, new BigDecimal("8.00")))));

        Bill twoUnitBill = billRepository.save(draftBill(company, vendor, suffix + "-B", "2.00"));
        PurchaseOrderBillAllocation finalAllocation = purchaseOrderService.allocateBill(orderId,
                twoUnitBill.getId(), List.of(new PurchaseOrderService.BillAllocationRequest(
                        orderLineId, twoUnitBill.getLineItems().getFirst().getId(), new BigDecimal("2.00"))))
                .getFirst();
        assertEquals(0, order.getTotalAmount().compareTo(
                firstAllocation.getFirst().getTotalAmount().add(finalAllocation.getTotalAmount())));
        assertEquals(0, order.getTotalTax().compareTo(
                firstAllocation.getFirst().getTaxAmount().add(finalAllocation.getTaxAmount())));
        assertEquals(PurchaseOrderStatus.COMPLETED, purchaseOrderService.findById(orderId).orElseThrow().getStatus());
        assertEquals(journalsBeforeMatching,
                journalRepository.findAllByCompanyId(company.getId()).size(),
                "PO approval, receipts, and draft-bill matching must not post journals");
        assertThrows(IllegalStateException.class, () -> purchaseOrderService.cancelReceipt(
                orderId, firstReceipt.getId()));
        assertThrows(IllegalStateException.class, () -> purchaseOrderService.cancel(orderId));
        assertThrows(IllegalStateException.class, () -> purchaseOrderService.receive(orderId,
                receipt("RCV-" + suffix + "-REPEAT", orderLineId, "1.00")));
    }

    @Test
    void allowsCancellationOfUnmatchedReceiptAndOrderAndKeepsCancelledAmountsOutOfTotals() {
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Company company = companyContext.requireCompany();
        Vendor vendor = vendorRepository.save(vendor(suffix, company));
        PurchaseOrder order = purchaseOrderService.create(new PurchaseOrderService.CreateRequest(
                vendor.getId(), "PO-CANCEL-" + suffix, LocalDate.now(), "QC", null,
                List.of(new PurchaseOrderService.OrderLineRequest(
                        "Returnable supplies", new BigDecimal("2.00"), new BigDecimal("12.50"), null))));
        Long lineId = order.getLines().getFirst().getId();
        purchaseOrderService.approve(order.getId());
        PurchaseOrderReceipt receipt = purchaseOrderService.receive(order.getId(),
                receipt("RCV-CANCEL-" + suffix, lineId, "1.00"));

        assertEquals("CANCELLED", purchaseOrderService.cancelReceipt(order.getId(), receipt.getId()).getStatus());
        assertEquals("CANCELLED", purchaseOrderService.cancelReceipt(order.getId(), receipt.getId()).getStatus());
        assertEquals(0, BigDecimal.ZERO.compareTo(
                receiptLineRepository.receivedQuantity(company.getId(), lineId)));
        assertEquals(PurchaseOrderStatus.APPROVED,
                purchaseOrderService.findById(order.getId()).orElseThrow().getStatus());
        assertEquals(PurchaseOrderStatus.CANCELLED, purchaseOrderService.cancel(order.getId()).getStatus());
        assertEquals(PurchaseOrderStatus.CANCELLED, purchaseOrderService.cancel(order.getId()).getStatus());
    }

    private PurchaseOrderService.ReceiptRequest receipt(String reference, Long lineId, String quantity) {
        return new PurchaseOrderService.ReceiptRequest(LocalDate.now(), reference,
                List.of(new PurchaseOrderService.ReceiptLineRequest(lineId, new BigDecimal(quantity))));
    }

    private Bill draftBill(Company company, Vendor vendor, String billNumber, String quantity) {
        Bill bill = new Bill();
        bill.setCompany(company);
        bill.setVendor(vendor);
        bill.setBillNumber("PO-BILL-" + billNumber);
        bill.setBillDate(LocalDate.now());
        bill.setDueDate(LocalDate.now().plusDays(30));
        bill.setStatus(BillStatus.DRAFT);
        bill.setTaxRegime("QC");
        bill.setSubtotal(new BigDecimal(quantity).multiply(new BigDecimal("10.00")));
        bill.setGstAmount(BigDecimal.ZERO);
        bill.setHstAmount(BigDecimal.ZERO);
        bill.setQstAmount(BigDecimal.ZERO);
        bill.setOtherTaxAmount(BigDecimal.ZERO);
        bill.setTotalAmount(bill.getSubtotal());
        BillLineItem line = new BillLineItem();
        line.setBill(bill);
        line.setDescription("Ordered supplies");
        line.setQuantity(new BigDecimal(quantity));
        line.setUnitPrice(new BigDecimal("10.00"));
        bill.getLineItems().add(line);
        return bill;
    }

    private Vendor vendor(String suffix, Company company) {
        Vendor vendor = new Vendor();
        vendor.setCompany(company);
        vendor.setName("Purchase order vendor " + suffix);
        vendor.setBusinessName("Purchase order vendor " + suffix);
        vendor.setEmail("purchase-order-" + suffix.toLowerCase() + "@example.test");
        vendor.setAddress("1 Purchase Street");
        vendor.setCity("Montréal");
        vendor.setProvince("QC");
        vendor.setPostalCode("H0H 0H0");
        vendor.setCountry("Canada");
        return vendor;
    }
}
