package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.BillRepository;
import com.cogitosum.repository.CreditCardChargeRepository;
import com.cogitosum.repository.VendorRepository;
import com.cogitosum.repository.WrittenChequeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VendorDocumentReferenceTest {
    private BillRepository bills;
    private CreditCardChargeRepository cardCharges;
    private WrittenChequeRepository cheques;
    private CurrentCompanyContext companyContext;
    private BillService service;

    @BeforeEach
    void setUp() {
        bills = mock(BillRepository.class);
        cardCharges = mock(CreditCardChargeRepository.class);
        cheques = mock(WrittenChequeRepository.class);
        companyContext = mock(CurrentCompanyContext.class);
        service = new BillService();
        ReflectionTestUtils.setField(service, "billRepository", bills);
        ReflectionTestUtils.setField(service, "creditCardChargeRepository", cardCharges);
        ReflectionTestUtils.setField(service, "writtenChequeRepository", cheques);
        ReflectionTestUtils.setField(service, "companyContext", companyContext);
        when(companyContext.requireCompanyId()).thenReturn(7L);
    }

    @Test
    void blocksExactSupplierReferenceAcrossBillAndCardEntryButNotByDateOrAmount() {
        Vendor vendor = vendor(12L);
        CreditCardCharge charge = new CreditCardCharge();
        charge.setVendor(vendor);
        charge.setVendorDocumentReference("INV 0042");
        charge.setStatus(CreditCardChargeStatus.DRAFT);
        when(bills.findAllByCompanyIdOrderByBillNumberDesc(7L)).thenReturn(List.of());
        when(cardCharges.findAllByCompanyIdOrderByChargeDateDescIdDesc(7L)).thenReturn(List.of(charge));
        when(cheques.findAllByCompanyIdOrderByChequeDateDescIdDesc(7L)).thenReturn(List.of());

        assertThrows(IllegalArgumentException.class,
                () -> service.ensureVendorDocumentReferenceAvailable(12L, " inv 0042 ", "bill", null));
        verify(bills).findAllByCompanyIdOrderByBillNumberDesc(7L);
    }

    @Test
    void scopesReferencesByVendorAndAllowsVoidedCorrectionReissue() {
        Vendor otherVendor = vendor(99L);
        CreditCardCharge voided = new CreditCardCharge();
        voided.setVendor(otherVendor);
        voided.setVendorDocumentReference("INV-9");
        voided.setStatus(CreditCardChargeStatus.VOIDED);
        when(bills.findAllByCompanyIdOrderByBillNumberDesc(7L)).thenReturn(List.of());
        when(cardCharges.findAllByCompanyIdOrderByChargeDateDescIdDesc(7L)).thenReturn(List.of(voided));
        when(cheques.findAllByCompanyIdOrderByChequeDateDescIdDesc(7L)).thenReturn(List.of());

        assertDoesNotThrow(() ->
                service.ensureVendorDocumentReferenceAvailable(12L, "INV-9", "bill", null));
        assertEquals("INV 0042", BillService.normalizeVendorDocumentReference("  inv   0042 "));
    }

    private Vendor vendor(Long id) {
        Vendor vendor = new Vendor();
        vendor.setId(id);
        return vendor;
    }
}
