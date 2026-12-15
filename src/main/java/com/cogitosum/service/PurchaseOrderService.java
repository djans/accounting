package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Service
public class PurchaseOrderService {
    private final PurchaseOrderRepository orderRepository;
    private final PurchaseOrderReceiptRepository receiptRepository;
    private final PurchaseOrderReceiptLineRepository receiptLineRepository;
    private final PurchaseOrderBillAllocationRepository allocationRepository;
    private final BillRepository billRepository;
    private final VendorRepository vendorRepository;
    private final ChartOfAccountRepository accountRepository;
    private final BillService billService;
    private final CurrentCompanyContext companyContext;

    public PurchaseOrderService(PurchaseOrderRepository orderRepository,
                                PurchaseOrderReceiptRepository receiptRepository,
                                PurchaseOrderReceiptLineRepository receiptLineRepository,
                                PurchaseOrderBillAllocationRepository allocationRepository,
                                BillRepository billRepository, VendorRepository vendorRepository,
                                ChartOfAccountRepository accountRepository, BillService billService,
                                CurrentCompanyContext companyContext) {
        this.orderRepository = orderRepository;
        this.receiptRepository = receiptRepository;
        this.receiptLineRepository = receiptLineRepository;
        this.allocationRepository = allocationRepository;
        this.billRepository = billRepository;
        this.vendorRepository = vendorRepository;
        this.accountRepository = accountRepository;
        this.billService = billService;
        this.companyContext = companyContext;
    }

    @Transactional
    public PurchaseOrder create(CreateRequest request) {
        Long companyId = companyContext.requireCompanyId();
        if (request == null || request.lines() == null || request.lines().isEmpty()) {
            throw new IllegalArgumentException("A purchase order must contain at least one line");
        }
        String number = requiredText(request.orderNumber(), "Order number", 100);
        if (orderRepository.existsByCompanyIdAndOrderNumber(companyId, number)) {
            throw new IllegalArgumentException("Purchase order number already exists");
        }
        Vendor vendor = vendorRepository.findByIdAndCompanyId(request.vendorId(), companyId)
                .orElseThrow(() -> new IllegalArgumentException("Vendor not found"));
        String taxRegime = requiredText(request.taxRegime(), "Tax regime", 30);
        PurchaseOrder order = new PurchaseOrder();
        order.setCompany(companyContext.requireCompany());
        order.setVendor(vendor);
        order.setOrderNumber(number);
        order.setOrderDate(request.orderDate() == null ? LocalDate.now() : request.orderDate());
        order.setTaxRegime(taxRegime);
        order.setNotes(request.notes());

        BigDecimal subtotal = BigDecimal.ZERO;
        BigDecimal taxTotal = BigDecimal.ZERO;
        int lineNumber = 1;
        for (OrderLineRequest lineRequest : request.lines()) {
            BigDecimal quantity = positive(lineRequest.quantity(), "Order quantity");
            BigDecimal unitPrice = nonNegativeMoney(lineRequest.unitPrice(), "Unit price");
            PurchaseOrderLine line = new PurchaseOrderLine();
            line.setPurchaseOrder(order);
            line.setLineNumber(lineNumber++);
            line.setDescription(requiredText(lineRequest.description(), "Line description", 500));
            line.setQuantity(quantity.setScale(2, RoundingMode.HALF_UP));
            line.setUnitPrice(unitPrice);
            line.setLineTotal(line.getQuantity().multiply(unitPrice).setScale(2, RoundingMode.HALF_UP));
            if (lineRequest.expenseAccountId() != null) {
                line.setExpenseAccount(accountRepository.findByIdAndCompanyId(
                                lineRequest.expenseAccountId(), companyId)
                        .orElseThrow(() -> new IllegalArgumentException("Expense account not found")));
            }
            List<PurchaseOrderTaxLine> taxLines = createTaxSnapshots(order, line);
            line.setTaxLines(taxLines);
            subtotal = subtotal.add(line.getLineTotal());
            taxTotal = taxTotal.add(taxLines.stream().map(PurchaseOrderTaxLine::getTaxAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add));
            order.getLines().add(line);
        }
        order.setSubtotal(subtotal);
        order.setTotalTax(taxTotal);
        order.setTotalAmount(subtotal.add(taxTotal));
        return orderRepository.save(order);
    }

    @Transactional
    public PurchaseOrder approve(Long id) {
        PurchaseOrder order = locked(id);
        if (order.getStatus() == PurchaseOrderStatus.APPROVED
                || order.getStatus() == PurchaseOrderStatus.PARTIALLY_RECEIVED
                || order.getStatus() == PurchaseOrderStatus.RECEIVED
                || order.getStatus() == PurchaseOrderStatus.COMPLETED) return order;
        requireStatus(order, PurchaseOrderStatus.DRAFT);
        order.setStatus(PurchaseOrderStatus.APPROVED);
        return orderRepository.save(order);
    }

    @Transactional
    public PurchaseOrderReceipt receive(Long orderId, ReceiptRequest request) {
        Long companyId = companyContext.requireCompanyId();
        PurchaseOrder order = locked(orderId);
        requireAccepted(order);
        if (request == null || request.lines() == null || request.lines().isEmpty()) {
            throw new IllegalArgumentException("A receipt must contain at least one line");
        }
        PurchaseOrderReceipt receipt = new PurchaseOrderReceipt();
        receipt.setCompany(companyContext.requireCompany());
        receipt.setPurchaseOrder(order);
        receipt.setReceiptDate(request.receiptDate() == null ? LocalDate.now() : request.receiptDate());
        receipt.setReference(trimToNull(request.reference(), 120));
        Set<Long> seen = new HashSet<>();
        for (ReceiptLineRequest receiptLine : request.lines()) {
            PurchaseOrderLine line = line(order, receiptLine.purchaseOrderLineId());
            if (!seen.add(line.getId())) throw new IllegalArgumentException("A purchase order line can appear once per receipt");
            BigDecimal quantity = positive(receiptLine.quantity(), "Received quantity")
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal receivedBefore = zero(receiptLineRepository.receivedQuantity(companyId, line.getId()));
            BigDecimal receivedAfter = receivedBefore.add(quantity);
            if (receivedAfter.compareTo(line.getQuantity()) > 0) {
                throw new IllegalArgumentException("Cumulative received quantity exceeds the accepted order");
            }
            BigDecimal amount = grossAmountForIncrement(line, receivedBefore, receivedAfter);
            BigDecimal amountBefore = zero(receiptLineRepository.receivedAmount(companyId, line.getId()));
            BigDecimal lineOrderAmount = lineGrossAmount(line);
            if (amountBefore.add(amount).compareTo(lineOrderAmount) > 0) {
                throw new IllegalArgumentException("Cumulative received amount exceeds the accepted order");
            }
            PurchaseOrderReceiptLine savedLine = new PurchaseOrderReceiptLine();
            savedLine.setReceipt(receipt);
            savedLine.setPurchaseOrderLine(line);
            savedLine.setQuantity(quantity);
            savedLine.setReceivedAmount(amount);
            receipt.getLines().add(savedLine);
        }
        PurchaseOrderReceipt saved = receiptRepository.save(receipt);
        refreshStatus(order, companyId);
        orderRepository.save(order);
        return saved;
    }

    @Transactional
    public PurchaseOrderReceipt cancelReceipt(Long orderId, Long receiptId) {
        Long companyId = companyContext.requireCompanyId();
        PurchaseOrder order = locked(orderId);
        PurchaseOrderReceipt receipt = receiptRepository.findByIdAndCompanyId(receiptId, companyId)
                .orElseThrow(() -> new IllegalArgumentException("Receipt not found"));
        if (!Objects.equals(receipt.getPurchaseOrder().getId(), order.getId())) {
            throw new IllegalArgumentException("Receipt does not belong to this purchase order");
        }
        if ("CANCELLED".equals(receipt.getStatus())) return receipt;
        for (PurchaseOrderReceiptLine line : receipt.getLines()) {
            BigDecimal received = zero(receiptLineRepository.receivedQuantity(companyId,
                    line.getPurchaseOrderLine().getId()));
            BigDecimal invoiced = zero(allocationRepository.invoicedQuantity(companyId,
                    line.getPurchaseOrderLine().getId()));
            if (received.subtract(line.getQuantity()).compareTo(invoiced) < 0) {
                throw new IllegalStateException("Receipt cannot be cancelled because an invoice allocation depends on it");
            }
        }
        receipt.setStatus("CANCELLED");
        receiptRepository.save(receipt);
        refreshStatus(order, companyId);
        orderRepository.save(order);
        return receipt;
    }

    @Transactional
    public List<PurchaseOrderBillAllocation> allocateBill(Long orderId, Long billId,
                                                          List<BillAllocationRequest> requests) {
        Long companyId = companyContext.requireCompanyId();
        PurchaseOrder order = locked(orderId);
        requireAccepted(order);
        Bill bill = billRepository.findLockedByIdAndCompanyId(billId, companyId)
                .orElseThrow(() -> new IllegalArgumentException("Bill not found"));
        if (bill.getStatus() != BillStatus.DRAFT
                || !Objects.equals(bill.getVendor().getId(), order.getVendor().getId())) {
            throw new IllegalArgumentException("Only a draft bill for the order vendor can be matched");
        }
        if (allocationRepository.existsByCompanyIdAndBillId(companyId, billId)) {
            throw new IllegalArgumentException("This bill is already matched to a purchase order");
        }
        if (requests == null || requests.isEmpty() || requests.size() != bill.getLineItems().size()) {
            throw new IllegalArgumentException("Every bill line must be matched to one purchase order line");
        }

        Map<Long, BillLineItem> billLines = new HashMap<>();
        bill.getLineItems().forEach(line -> billLines.put(line.getId(), line));
        Set<Long> seenBillLines = new HashSet<>();
        Set<Long> seenOrderLines = new HashSet<>();
        List<PurchaseOrderBillAllocation> saved = new ArrayList<>();
        Map<String, TaxAggregate> taxAggregates = new LinkedHashMap<>();
        BigDecimal netTotal = BigDecimal.ZERO;
        BigDecimal taxTotal = BigDecimal.ZERO;

        for (BillAllocationRequest request : requests) {
            PurchaseOrderLine orderLine = line(order, request.purchaseOrderLineId());
            if (!seenOrderLines.add(orderLine.getId())) {
                throw new IllegalArgumentException("A purchase order line can appear once per bill");
            }
            BillLineItem billLine = billLines.get(request.billLineId());
            if (billLine == null || !seenBillLines.add(billLine.getId())) {
                throw new IllegalArgumentException("Each bill line must be matched exactly once");
            }
            BigDecimal quantity = positive(request.quantity(), "Invoiced quantity")
                    .setScale(2, RoundingMode.HALF_UP);
            if (quantity.compareTo(billLine.getQuantity()) != 0
                    || quantity.compareTo(orderLine.getQuantity()) > 0
                    || billLine.getUnitPrice().compareTo(orderLine.getUnitPrice()) != 0) {
                throw new IllegalArgumentException("Bill line quantity and price must match the order allocation");
            }
            BigDecimal received = zero(receiptLineRepository.receivedQuantity(companyId, orderLine.getId()));
            BigDecimal invoicedBefore = zero(allocationRepository.invoicedQuantity(companyId, orderLine.getId()));
            BigDecimal invoicedAfter = invoicedBefore.add(quantity);
            if (invoicedAfter.compareTo(orderLine.getQuantity()) > 0 || invoicedAfter.compareTo(received) > 0) {
                throw new IllegalArgumentException("Cumulative invoiced quantity cannot exceed received order quantity");
            }
            BigDecimal netAmount = quantity.multiply(orderLine.getUnitPrice()).setScale(2, RoundingMode.HALF_UP);
            BigDecimal taxAmount = addTaxIncrement(orderLine, invoicedBefore, invoicedAfter, taxAggregates);
            BigDecimal totalAmount = netAmount.add(taxAmount);
            BigDecimal amountBefore = zero(allocationRepository.invoicedAmount(companyId, orderLine.getId()));
            if (amountBefore.add(totalAmount).compareTo(lineGrossAmount(orderLine)) > 0) {
                throw new IllegalArgumentException("Cumulative invoiced amount exceeds the accepted order");
            }
            billLine.setExpenseAccount(orderLine.getExpenseAccount());
            netTotal = netTotal.add(netAmount);
            taxTotal = taxTotal.add(taxAmount);

            PurchaseOrderBillAllocation allocation = new PurchaseOrderBillAllocation();
            allocation.setCompany(companyContext.requireCompany());
            allocation.setPurchaseOrder(order);
            allocation.setPurchaseOrderLine(orderLine);
            allocation.setBill(bill);
            allocation.setBillLine(billLine);
            allocation.setQuantity(quantity);
            allocation.setNetAmount(netAmount);
            allocation.setTaxAmount(taxAmount);
            allocation.setTotalAmount(totalAmount);
            saved.add(allocation);
        }
        if (seenBillLines.size() != bill.getLineItems().size()
                || bill.getSubtotal().compareTo(netTotal) != 0) {
            throw new IllegalArgumentException("Bill subtotal and lines must match their purchase order allocations");
        }
        applyTaxSnapshots(bill, taxAggregates.values());
        bill.setTaxRegime(order.getTaxRegime());
        bill.setSubtotal(netTotal);
        bill.setGstAmount(sumTaxByType(taxAggregates, "GST", "TPS"));
        bill.setHstAmount(sumTaxByType(taxAggregates, "HST"));
        bill.setQstAmount(sumTaxByType(taxAggregates, "QST", "TVQ"));
        bill.setOtherTaxAmount(taxTotal.subtract(bill.getGstAmount()).subtract(bill.getHstAmount())
                .subtract(bill.getQstAmount()));
        bill.setTotalAmount(netTotal.add(taxTotal));
        billRepository.save(bill);
        List<PurchaseOrderBillAllocation> persisted = allocationRepository.saveAll(saved);
        refreshStatus(order, companyId);
        orderRepository.save(order);
        return persisted;
    }

    @Transactional
    public PurchaseOrder cancel(Long id) {
        Long companyId = companyContext.requireCompanyId();
        PurchaseOrder order = locked(id);
        if (order.getStatus() == PurchaseOrderStatus.CANCELLED) return order;
        if (order.getStatus() != PurchaseOrderStatus.DRAFT && order.getStatus() != PurchaseOrderStatus.APPROVED) {
            throw new IllegalStateException("An order with receipts or bill allocations cannot be cancelled");
        }
        for (PurchaseOrderLine line : order.getLines()) {
            if (zero(receiptLineRepository.receivedQuantity(companyId, line.getId())).signum() > 0
                    || zero(allocationRepository.invoicedQuantity(companyId, line.getId())).signum() > 0) {
                throw new IllegalStateException("An order with receipts or bill allocations cannot be cancelled");
            }
        }
        order.setStatus(PurchaseOrderStatus.CANCELLED);
        order.setCancelledAt(LocalDateTime.now());
        return orderRepository.save(order);
    }

    @Transactional(readOnly = true)
    public Optional<PurchaseOrder> findById(Long id) {
        return orderRepository.findByIdAndCompanyId(id, companyContext.requireCompanyId());
    }

    @Transactional(readOnly = true)
    public List<PurchaseOrder> findAll() {
        return orderRepository.findAllByCompanyIdOrderByOrderDateDescIdDesc(companyContext.requireCompanyId());
    }

    private List<PurchaseOrderTaxLine> createTaxSnapshots(PurchaseOrder order, PurchaseOrderLine line) {
        Bill temporary = new Bill();
        temporary.setCompany(order.getCompany());
        temporary.setVendor(order.getVendor());
        temporary.setTaxRegime(order.getTaxRegime());
        BillLineItem tempLine = new BillLineItem();
        tempLine.setBill(temporary);
        tempLine.setDescription(line.getDescription());
        tempLine.setQuantity(line.getQuantity());
        tempLine.setUnitPrice(line.getUnitPrice());
        tempLine.setExpenseAccount(line.getExpenseAccount());
        temporary.setLineItems(new ArrayList<>(List.of(tempLine)));
        billService.calculateBillTotals(temporary, order.getTaxRegime());
        List<PurchaseOrderTaxLine> snapshots = new ArrayList<>();
        for (TaxDocumentLine source : temporary.getTaxLines()) {
            PurchaseOrderTaxLine snapshot = new PurchaseOrderTaxLine();
            snapshot.setPurchaseOrderLine(line);
            snapshot.setTaxItem(source.getTaxItem());
            snapshot.setTaxItemCode(source.getTaxItemCode());
            snapshot.setTaxItemName(source.getTaxItemName());
            snapshot.setTaxRate(source.getTaxRate());
            snapshot.setAgencyCode(source.getAgencyCode());
            snapshot.setAgencyName(source.getAgencyName());
            snapshot.setPayableAccountNumber(source.getPayableAccountNumber());
            snapshot.setItcAccountNumber(source.getItcAccountNumber());
            snapshot.setPurchaseReturnLine(source.getPurchaseReturnLine());
            snapshot.setTaxableBase(source.getTaxableBase());
            snapshot.setTaxAmount(source.getTaxAmount());
            snapshots.add(snapshot);
        }
        if (snapshots.isEmpty()) {
            TaxRegime regime = billService.getRegimes().stream()
                    .filter(value -> value.code().equals(temporary.getTaxRegime()))
                    .findFirst().orElse(null);
            addLegacyTaxSnapshot(snapshots, line, "GST", "GST", "GST", "Canada Revenue Agency",
                    BillPostingService.TPS_ITC, temporary.getGstAmount(), regime == null ? BigDecimal.ZERO : regime.gstRate());
            addLegacyTaxSnapshot(snapshots, line, "HST", "HST", "HST", "Canada Revenue Agency",
                    BillPostingService.HST_ITC, temporary.getHstAmount(), regime == null ? BigDecimal.ZERO : regime.hstRate());
            addLegacyTaxSnapshot(snapshots, line, "QST", "QST", "QST", "Revenu Québec",
                    BillPostingService.TVQ_ITC, temporary.getQstAmount(), regime == null ? BigDecimal.ZERO : regime.qstRate());
        }
        return snapshots;
    }

    private void addLegacyTaxSnapshot(List<PurchaseOrderTaxLine> snapshots, PurchaseOrderLine line,
                                      String code, String name, String agencyCode, String agencyName,
                                      String itcAccount, BigDecimal amount, BigDecimal rate) {
        if (amount == null || amount.signum() == 0) return;
        PurchaseOrderTaxLine snapshot = new PurchaseOrderTaxLine();
        snapshot.setPurchaseOrderLine(line);
        snapshot.setTaxItemCode(code);
        snapshot.setTaxItemName(name);
        snapshot.setTaxRate(rate);
        snapshot.setAgencyCode(agencyCode);
        snapshot.setAgencyName(agencyName);
        snapshot.setItcAccountNumber(itcAccount);
        snapshot.setPurchaseReturnLine(code);
        snapshot.setTaxableBase(line.getLineTotal());
        snapshot.setTaxAmount(amount);
        snapshots.add(snapshot);
    }

    private BigDecimal addTaxIncrement(PurchaseOrderLine line, BigDecimal before, BigDecimal after,
                                       Map<String, TaxAggregate> aggregates) {
        BigDecimal taxAdded = BigDecimal.ZERO;
        for (PurchaseOrderTaxLine source : line.getTaxLines()) {
            BigDecimal beforeTax = prorated(source.getTaxAmount(), before, line.getQuantity());
            BigDecimal afterTax = prorated(source.getTaxAmount(), after, line.getQuantity());
            BigDecimal delta = afterTax.subtract(beforeTax);
            String key = source.getTaxItemCode().toUpperCase(Locale.ROOT);
            TaxAggregate aggregate = aggregates.computeIfAbsent(key, ignored -> new TaxAggregate(source));
            aggregate.add(source, delta, prorated(source.getTaxableBase(), after, line.getQuantity())
                    .subtract(prorated(source.getTaxableBase(), before, line.getQuantity())));
            taxAdded = taxAdded.add(delta);
        }
        return taxAdded;
    }

    private void applyTaxSnapshots(Bill bill, Collection<TaxAggregate> aggregates) {
        List<TaxDocumentLine> snapshots = new ArrayList<>();
        for (TaxAggregate aggregate : aggregates) {
            PurchaseOrderTaxLine source = aggregate.source;
            TaxDocumentLine line = new TaxDocumentLine();
            line.setCompany(companyContext.requireCompany());
            line.setBill(bill);
            line.setTaxItem(source.getTaxItem());
            line.setTaxItemCode(source.getTaxItemCode());
            line.setTaxItemName(source.getTaxItemName());
            line.setTaxRate(source.getTaxRate());
            line.setAgencyCode(source.getAgencyCode());
            line.setAgencyName(source.getAgencyName());
            line.setPayableAccountNumber(source.getPayableAccountNumber());
            line.setItcAccountNumber(source.getItcAccountNumber());
            line.setPurchaseReturnLine(source.getPurchaseReturnLine());
            line.setSalesTax(false);
            line.setTaxableBase(aggregate.taxableBase);
            line.setTaxAmount(aggregate.taxAmount);
            snapshots.add(line);
        }
        bill.setTaxLines(snapshots);
    }

    private BigDecimal sumTaxByType(Map<String, TaxAggregate> values, String... codes) {
        Set<String> normalized = Arrays.stream(codes).map(code -> code.toUpperCase(Locale.ROOT))
                .collect(java.util.stream.Collectors.toSet());
        return values.entrySet().stream().filter(entry -> normalized.contains(entry.getKey()))
                .map(entry -> entry.getValue().taxAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal grossAmountForIncrement(PurchaseOrderLine line, BigDecimal before, BigDecimal after) {
        BigDecimal net = after.subtract(before).multiply(line.getUnitPrice()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal tax = line.getTaxLines().stream()
                .map(snapshot -> prorated(snapshot.getTaxAmount(), after, line.getQuantity())
                        .subtract(prorated(snapshot.getTaxAmount(), before, line.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return net.add(tax);
    }

    private BigDecimal lineGrossAmount(PurchaseOrderLine line) {
        return line.getLineTotal().add(line.getTaxLines().stream().map(PurchaseOrderTaxLine::getTaxAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private BigDecimal prorated(BigDecimal amount, BigDecimal quantity, BigDecimal orderedQuantity) {
        if (quantity.compareTo(orderedQuantity) == 0) return amount;
        return amount.multiply(quantity).divide(orderedQuantity, 2, RoundingMode.HALF_UP);
    }

    private void refreshStatus(PurchaseOrder order, Long companyId) {
        boolean allReceived = true;
        boolean allInvoiced = true;
        boolean anyReceived = false;
        for (PurchaseOrderLine line : order.getLines()) {
            BigDecimal received = zero(receiptLineRepository.receivedQuantity(companyId, line.getId()));
            BigDecimal invoiced = zero(allocationRepository.invoicedQuantity(companyId, line.getId()));
            anyReceived |= received.signum() > 0;
            allReceived &= received.compareTo(line.getQuantity()) >= 0;
            allInvoiced &= invoiced.compareTo(line.getQuantity()) >= 0;
        }
        if (allReceived && allInvoiced) order.setStatus(PurchaseOrderStatus.COMPLETED);
        else if (allReceived) order.setStatus(PurchaseOrderStatus.RECEIVED);
        else if (anyReceived) order.setStatus(PurchaseOrderStatus.PARTIALLY_RECEIVED);
        else order.setStatus(PurchaseOrderStatus.APPROVED);
    }

    private PurchaseOrderLine line(PurchaseOrder order, Long lineId) {
        return order.getLines().stream().filter(line -> Objects.equals(line.getId(), lineId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Purchase order line not found"));
    }

    private PurchaseOrder locked(Long id) {
        return orderRepository.findLockedByIdAndCompanyId(id, companyContext.requireCompanyId())
                .orElseThrow(() -> new IllegalArgumentException("Purchase order not found"));
    }

    private void requireAccepted(PurchaseOrder order) {
        if (order.getStatus() != PurchaseOrderStatus.APPROVED
                && order.getStatus() != PurchaseOrderStatus.PARTIALLY_RECEIVED
                && order.getStatus() != PurchaseOrderStatus.RECEIVED) {
            throw new IllegalStateException("Only an accepted purchase order can be received or billed");
        }
    }

    private void requireStatus(PurchaseOrder order, PurchaseOrderStatus status) {
        if (order.getStatus() != status) throw new IllegalStateException("Purchase order is not " + status);
    }

    private String requiredText(String value, String label, int maxLength) {
        if (value == null || value.isBlank() || value.trim().length() > maxLength) {
            throw new IllegalArgumentException(label + " is required and cannot exceed " + maxLength + " characters");
        }
        return value.trim();
    }

    private String trimToNull(String value, int maxLength) {
        if (value == null || value.isBlank()) return null;
        if (value.trim().length() > maxLength) throw new IllegalArgumentException("Reference is too long");
        return value.trim();
    }

    private BigDecimal positive(BigDecimal value, String label) {
        if (value == null || value.signum() <= 0 || value.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException(label + " must be positive with at most two decimals");
        }
        return value;
    }

    private BigDecimal nonNegativeMoney(BigDecimal value, String label) {
        if (value == null || value.signum() < 0 || value.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException(label + " must be non-negative with at most two decimals");
        }
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal zero(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }

    private static final class TaxAggregate {
        private final PurchaseOrderTaxLine source;
        private BigDecimal taxableBase = BigDecimal.ZERO;
        private BigDecimal taxAmount = BigDecimal.ZERO;
        private TaxAggregate(PurchaseOrderTaxLine source) { this.source = source; }
        private void add(PurchaseOrderTaxLine candidate, BigDecimal tax, BigDecimal base) {
            if (!Objects.equals(source.getTaxRate(), candidate.getTaxRate())
                    || !Objects.equals(source.getAgencyCode(), candidate.getAgencyCode())
                    || !Objects.equals(source.getItcAccountNumber(), candidate.getItcAccountNumber())) {
                throw new IllegalArgumentException("Bill lines use incompatible snapshots for the same tax code");
            }
            taxAmount = taxAmount.add(tax);
            taxableBase = taxableBase.add(base);
        }
    }

    public record CreateRequest(Long vendorId, String orderNumber, LocalDate orderDate, String taxRegime,
                                String notes, List<OrderLineRequest> lines) {}
    public record OrderLineRequest(String description, BigDecimal quantity, BigDecimal unitPrice,
                                   Long expenseAccountId) {}
    public record ReceiptRequest(LocalDate receiptDate, String reference, List<ReceiptLineRequest> lines) {}
    public record ReceiptLineRequest(Long purchaseOrderLineId, BigDecimal quantity) {}
    public record BillAllocationRequest(Long purchaseOrderLineId, Long billLineId, BigDecimal quantity) {}
}
