package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.InvoiceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

public class TaxCalculationTest {

    @Mock
    private TaxCodeService taxCodeService;

    @Mock
    private InvoiceRepository invoiceRepository;

    @Mock
    private CurrentCompanyContext companyContext;

    @InjectMocks
    private InvoiceService invoiceService;

    @BeforeEach
    public void setup() {
        MockitoAnnotations.openMocks(this);
        org.springframework.test.util.ReflectionTestUtils.setField(
                invoiceService, "taxCalculationService", new TaxCalculationService());
    }

    @Test
    public void calculateInvoiceTotals_UsesTaxGroups() {
        // Setup Tax Items
        TaxItem tps = new TaxItem();
        tps.setCode("TPS");
        tps.setName("TPS");
        tps.setRate(new BigDecimal("0.05"));
        tps.setForSales(true);
        TaxAgency cra = new TaxAgency();
        cra.setCode("CRA");
        cra.setName("Canada Revenue Agency");
        tps.setAgency(cra);

        TaxItem tvq = new TaxItem();
        tvq.setCode("TVQ");
        tvq.setName("TVQ");
        tvq.setRate(new BigDecimal("0.10")); // 10% for easy math
        tvq.setForSales(true);
        tvq.setAgency(cra);

        // Setup Tax Group
        TaxGroup qcGroup = new TaxGroup();
        qcGroup.setCode("QC_GROUP");
        qcGroup.setTaxItems(List.of(tps, tvq));

        // Setup Tax Code (the high-level mapping)
        TaxCode qcTaxCode = new TaxCode();
        qcTaxCode.setCode("QC"); // This is what the invoice will look for
        qcTaxCode.setSalesTaxGroup(qcGroup);

        when(taxCodeService.getAllCodes()).thenReturn(List.of(qcTaxCode));

        // Setup Invoice
        Customer customer = new Customer();
        customer.setProvince("QC");

        Invoice invoice = new Invoice();
        invoice.setCustomer(customer);
        
        LineItem item = new LineItem();
        item.setQuantity(new BigDecimal("1"));
        item.setUnitPrice(new BigDecimal("100.00"));
        invoice.getLineItems().add(item);

        // Execute
        invoiceService.calculateInvoiceTotals(invoice);

        // Verify
        // Subtotal: 100.00
        // TPS (5%): 5.00
        // TVQ (10%): 10.00
        // Total: 115.00
        assertEquals(new BigDecimal("100.00"), invoice.getSubtotal());
        assertEquals(new BigDecimal("5.00"), invoice.getGstAmount());
        assertEquals(new BigDecimal("10.00"), invoice.getQstAmount());
        assertEquals(new BigDecimal("115.00"), invoice.getTotalAmount());
    }

    @Test
    void calculateInvoiceTotals_UsesCompanyDefaultProvinceWhenCustomerProvinceIsMissing() {
        Company company = new Company();
        company.setDefaultTaxProvince("QC");
        when(companyContext.requireCompany()).thenReturn(company);
        when(taxCodeService.getAllCodes()).thenReturn(List.of());

        Customer customer = new Customer();
        Invoice invoice = new Invoice();
        invoice.setCustomer(customer);
        LineItem item = new LineItem();
        item.setQuantity(BigDecimal.ONE);
        item.setUnitPrice(new BigDecimal("100.00"));
        invoice.getLineItems().add(item);

        invoiceService.calculateInvoiceTotals(invoice);

        assertEquals(new BigDecimal("5.00"), invoice.getGstAmount());
        assertEquals(new BigDecimal("0.00"), invoice.getHstAmount());
        assertEquals(new BigDecimal("9.98"), invoice.getQstAmount());
        assertEquals(new BigDecimal("114.98"), invoice.getTotalAmount());
    }

    @Test
    void customerProvinceTakesPrecedenceOverCompanyDefaultProvince() {
        Company company = new Company();
        company.setDefaultTaxProvince("QC");
        when(companyContext.requireCompany()).thenReturn(company);
        when(taxCodeService.getAllCodes()).thenReturn(List.of());

        Customer customer = new Customer();
        customer.setProvince("ON");
        Invoice invoice = new Invoice();
        invoice.setCustomer(customer);
        LineItem item = new LineItem();
        item.setQuantity(BigDecimal.ONE);
        item.setUnitPrice(new BigDecimal("100.00"));
        invoice.getLineItems().add(item);

        invoiceService.calculateInvoiceTotals(invoice);

        assertEquals(new BigDecimal("0.00"), invoice.getGstAmount());
        assertEquals(new BigDecimal("13.00"), invoice.getHstAmount());
        assertEquals(new BigDecimal("0.00"), invoice.getQstAmount());
        assertEquals(new BigDecimal("113.00"), invoice.getTotalAmount());
    }

    @Test
    void rejectsIncompleteTaxItemsAndKeepsCalculatedTaxSnapshotsImmutable() {
        TaxCalculationService calculationService = new TaxCalculationService();
        TaxItem incomplete = new TaxItem();
        incomplete.setCode("GST");
        incomplete.setName("GST");
        incomplete.setRate(new BigDecimal("0.05000"));
        incomplete.setForSales(true);
        TaxGroup incompleteGroup = new TaxGroup();
        incompleteGroup.setTaxItems(List.of(incomplete));
        assertThrows(IllegalStateException.class, () ->
                calculationService.calculate(incompleteGroup, new BigDecimal("100.00"), true, new Company()));

        TaxAgency agency = new TaxAgency();
        agency.setCode("CRA");
        agency.setName("Canada Revenue Agency");
        TaxItem item = new TaxItem();
        item.setCode("GST");
        item.setName("GST");
        item.setRate(new BigDecimal("0.05000"));
        item.setForSales(true);
        item.setAgency(agency);
        TaxGroup group = new TaxGroup();
        group.setTaxItems(List.of(item));

        TaxDocumentLine snapshot = calculationService.calculate(
                group, new BigDecimal("100.00"), true, new Company()).lines().get(0);
        item.setRate(new BigDecimal("0.10000"));

        assertEquals(new BigDecimal("0.05000"), snapshot.getTaxRate());
        assertEquals(new BigDecimal("5.00"), snapshot.getTaxAmount());
    }
}
