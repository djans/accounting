package com.cogitosum.web;

import com.cogitosum.entity.AccountType;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.GeneralLedger;
import com.cogitosum.service.ChartOfAccountService;
import com.cogitosum.service.GeneralLedgerService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LedgerWebControllerTest {

    @Test
    void listsLedgerAccountsAndAccountTypesForFiltering() {
        GeneralLedgerService ledgerService = mock(GeneralLedgerService.class);
        ChartOfAccountService chartOfAccountService = mock(ChartOfAccountService.class);
        when(ledgerService.getAllLedgerAccounts()).thenReturn(List.of());
        LedgerWebController controller = new LedgerWebController();
        ReflectionTestUtils.setField(controller, "generalLedgerService", ledgerService);
        ReflectionTestUtils.setField(controller, "chartOfAccountService", chartOfAccountService);
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller.list(model);

        assertEquals("ledger/list", view);
        assertEquals(List.of(), model.get("ledgers"));
        assertEquals(Map.of(), model.get("ledgerBalances"));
        assertArrayEquals(AccountType.values(), (AccountType[]) model.get("accountTypes"));
    }

    @Test
    void includesOpeningBalanceWhenCalculatingLedgerAccountBalance() {
        GeneralLedgerService ledgerService = mock(GeneralLedgerService.class);
        ChartOfAccountService chartOfAccountService = mock(ChartOfAccountService.class);
        ChartOfAccount asset = new ChartOfAccount();
        asset.setId(1000L);
        asset.setAccountType(AccountType.ASSET);
        asset.setOpeningBalance(new BigDecimal("35751.26"));
        asset.setOpeningBalanceDate(LocalDate.of(2026, 1, 1));
        GeneralLedger assetLedger = ledger(asset, "3911.66", "0.00");
        when(ledgerService.getAllLedgerAccounts()).thenReturn(List.of(assetLedger));
        when(chartOfAccountService.getBalancesAsOf(anyList(), any(LocalDate.class)))
                .thenReturn(Map.of(1000L, new BigDecimal("39662.92")));

        LedgerWebController controller = new LedgerWebController();
        ReflectionTestUtils.setField(controller, "generalLedgerService", ledgerService);
        ReflectionTestUtils.setField(controller, "chartOfAccountService", chartOfAccountService);
        ExtendedModelMap model = new ExtendedModelMap();

        controller.list(model);

        assertEquals(Map.of(1000L, new BigDecimal("39662.92")), model.get("ledgerBalances"));
        verify(chartOfAccountService).getBalancesAsOf(List.of(asset), LocalDate.now());
    }

    @Test
    void selectsAnAccountAndLoadsItsOwnLedgerBalances() {
        GeneralLedgerService ledgerService = mock(GeneralLedgerService.class);
        ChartOfAccount account = new ChartOfAccount();
        account.setId(12L);
        account.setAccountType(AccountType.ASSET);
        GeneralLedger ledger = new GeneralLedger();
        ledger.setAccount(account);
        when(ledgerService.getLedgerByAccountId(12L)).thenReturn(Optional.of(ledger));
        when(ledgerService.getAllLedgerAccounts()).thenReturn(List.of(ledger));

        LedgerWebController controller = new LedgerWebController();
        ReflectionTestUtils.setField(controller, "generalLedgerService", ledgerService);
        ExtendedModelMap model = new ExtendedModelMap();
        RedirectAttributesModelMap redirectAttributes = new RedirectAttributesModelMap();

        String view = controller.selectAccount(12L, model, redirectAttributes);

        assertEquals("ledger/form", view);
        assertEquals(ledger, model.get("ledger"));
        assertEquals(List.of(ledger), model.get("ledgerAccounts"));
    }

    private GeneralLedger ledger(ChartOfAccount account, String debit, String credit) {
        GeneralLedger ledger = new GeneralLedger();
        ledger.setAccount(account);
        ledger.setDebitBalance(new BigDecimal(debit));
        ledger.setCreditBalance(new BigDecimal(credit));
        return ledger;
    }
}
