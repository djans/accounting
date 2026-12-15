package com.cogitosum.web;

import com.cogitosum.entity.AccountCategory;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.JournalEntry;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.entity.BankReconciliationSession;
import com.cogitosum.entity.UserRole;
import com.cogitosum.config.DatabaseSchemaLoginSuccessHandler;
import com.cogitosum.config.PasswordEncoderConfig;
import com.cogitosum.config.SecurityConfig;
import com.cogitosum.service.AppUserDetailsService;
import com.cogitosum.service.BankReconciliationService;
import com.cogitosum.service.BankReconciliationReportPdfService;
import com.cogitosum.service.CurrentCompanyContext;
import com.cogitosum.service.GeneralJournalService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

@WebMvcTest(ReconcileWebController.class)
@AutoConfigureMockMvc
@Import({SecurityConfig.class, PasswordEncoderConfig.class})
class ReconcileWebControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private BankReconciliationService reconciliationService;

    @MockitoBean
    private BankReconciliationReportPdfService reportPdfService;

    @MockitoBean
    private GeneralJournalService journalService;

    @MockitoBean
    private CurrentCompanyContext companyContext;

    @MockitoBean
    private AppUserDetailsService appUserDetailsService;

    @MockitoBean
    private DatabaseSchemaLoginSuccessHandler loginSuccessHandler;

    @MockitoBean
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setCompanyRoleForSecurityFilter() {
        when(companyContext.currentMembershipRole()).thenAnswer(invocation -> switch (
                SecurityContextHolder.getContext().getAuthentication().getName()) {
            case "accountant" -> Optional.of(UserRole.ACCOUNTANT);
            case "bookkeeper" -> Optional.of(UserRole.BOOKKEEPER);
            default -> Optional.of(UserRole.ADMIN);
        });
        when(companyContext.isSuperAdmin()).thenReturn(false);
    }

    @Test
    void reconcileListsOnlyBankAccountsProvidedByTheService() throws Exception {
        ChartOfAccount account = bankAccount(1L);
        when(reconciliationService.getBankAccounts()).thenReturn(List.of(
                new BankReconciliationService.BankAccountSummary(account, new BigDecimal("125.00"))));

        mvc.perform(get("/reconcile").with(user("admin").roles("AUDITOR")))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("rows"))
                .andExpect(view().name("reconcile"));
    }

    @Test
    void reconcileAccountDisplaysJournalEntriesAndServerOpeningBalance() throws Exception {
        ChartOfAccount account = bankAccount(1L);
        GeneralJournal journal = new GeneralJournal();
        journal.setJournalDate(LocalDate.of(2026, 1, 30));
        journal.setJournalNumber("GJ-42");
        journal.setNarrative("Bank deposit");
        JournalEntry entry = new JournalEntry();
        entry.setId(20L);
        entry.setJournal(journal);
        entry.setDescription("Customer payment");
        entry.setDebit(new BigDecimal("25.00"));
        entry.setCredit(BigDecimal.ZERO);
        when(reconciliationService.getBankAccount(1L)).thenReturn(account);
        when(reconciliationService.getEligibleJournalEntries(1L)).thenReturn(List.of(entry));
        when(reconciliationService.getOpeningBalance(1L, LocalDate.now()))
                .thenReturn(new BigDecimal("25.00"));

        mvc.perform(get("/reconcile/account/1").with(user("admin").roles("AUDITOR")))
                .andExpect(status().isOk())
                .andExpect(model().attribute("account", account))
                .andExpect(model().attribute("journalEntries", List.of(entry)))
                .andExpect(model().attribute("openingBalance", new BigDecimal("25.00")))
                .andExpect(content().string(containsString("name=\"entryIds\"")))
                .andExpect(content().string(containsString("id=\"toggleAllEntries\"")))
                .andExpect(content().string(containsString("Customer payment")))
                .andExpect(content().string(not(containsString("Import bank statement CSV"))))
                .andExpect(view().name("reconcile_details"));
    }

    @Test
    void openingBalanceEndpointUsesTheRequestedStatementDate() throws Exception {
        when(reconciliationService.getOpeningBalance(1L, LocalDate.of(2026, 1, 31)))
                .thenReturn(new BigDecimal("25.00"));

        mvc.perform(get("/reconcile/account/1/opening-balance")
                        .param("statementDate", "2026-01-31")
                        .with(user("admin").roles("AUDITOR")))
                .andExpect(status().isOk())
                .andExpect(content().string("25.00"));
    }

    @Test
    void importedTransactionMatchDelegatesToService() throws Exception {
        mvc.perform(post("/reconcile/transactions/31/match")
                        .param("accountId", "1")
                        .param("journalEntryId", "41")
                        .with(user("admin").roles("AUDITOR"))
                        .with(SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/reconcile/account/1"));

        verify(reconciliationService).matchImportedTransaction(31L, 41L);
    }

    @Test
    void bankAccountImportDispatchesSupportedStatementFormats() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "statement.ofx", "application/octet-stream",
                "OFX".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        when(reconciliationService.importOfx(eq(1L), any(byte[].class)))
                .thenReturn(new BankReconciliationService.ImportResult(2, "hash"));

        mvc.perform(multipart("/reconcile/account/1/import").file(file)
                        .with(user("admin").roles("AUDITOR"))
                        .with(SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/reconcile/account/1"));

        verify(reconciliationService).importOfx(eq(1L), any(byte[].class));
    }

    @Test
    void reportsListsCompletedSessionsForDownload() throws Exception {
        BankReconciliationSession session = session(31L);
        when(companyContext.requireCurrentRole()).thenReturn(UserRole.ADMIN);
        when(reportPdfService.getCompanySessions()).thenReturn(List.of(session));

        mvc.perform(get("/reconcile/reports").with(user("admin").roles("AUDITOR")))
                .andExpect(status().isOk())
                .andExpect(view().name("reconcile_reports"))
                .andExpect(content().string(containsString("2026-09-30")))
                .andExpect(content().string(containsString("/reconcile/sessions/31/report.pdf")))
                .andExpect(content().string(containsString("data-reopen-modal-target")));
    }

    @Test
    void reopeningDelegatesToServiceAndRequiresCsrf() throws Exception {
        mvc.perform(post("/reconcile/sessions/31/reopen")
                        .param("reason", "Corrected statement")
                        .with(user("admin").roles("AUDITOR"))
                        .with(SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/reconcile/reports"));

        verify(reconciliationService).reopenReconciliation(31L, "Corrected statement");
    }

    @Test
    void reopeningWithoutCsrfIsRejectedBeforeCallingTheService() throws Exception {
        mvc.perform(post("/reconcile/sessions/31/reopen")
                        .param("reason", "Correction")
                        .with(user("admin").roles("AUDITOR")))
                .andExpect(status().isForbidden());

        verify(reconciliationService, org.mockito.Mockito.never()).reopenReconciliation(any(), any());
    }

    @Test
    void reopeningIsForbiddenForBookkeepersEvenWithCsrf() throws Exception {
        mvc.perform(post("/reconcile/sessions/31/reopen")
                        .param("reason", "Correction")
                        .with(user("bookkeeper").roles("AUDITOR"))
                        .with(SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().isForbidden());

        verify(reconciliationService, org.mockito.Mockito.never()).reopenReconciliation(any(), any());
    }

    @Test
    void ruleFromPostedJournalPrefillsMatchAndSingleCounterpartAccount() throws Exception {
        GeneralJournal journal = new GeneralJournal();
        journal.setId(42L);
        journal.setJournalNumber("JL-EXAMPLE");
        journal.setNarrative("Monthly bank charge");
        journal.setStatus(JournalStatus.POSTED);

        JournalEntry bankEntry = new JournalEntry();
        bankEntry.setJournal(journal);
        bankEntry.setAccount(bankAccount(1L));
        bankEntry.setDescription("Service fee");

        ChartOfAccount expenseAccount = new ChartOfAccount();
        expenseAccount.setId(2L);
        expenseAccount.setAccountNumber("6100");
        expenseAccount.setAccountName("Bank fees");
        expenseAccount.setCategory(AccountCategory.EXPENSE);
        expenseAccount.setActive(true);
        JournalEntry expenseEntry = new JournalEntry();
        expenseEntry.setJournal(journal);
        expenseEntry.setAccount(expenseAccount);
        journal.getEntries().addAll(List.of(bankEntry, expenseEntry));

        when(journalService.getJournalById(42L)).thenReturn(Optional.of(journal));
        when(reconciliationService.getCategorizationRules()).thenReturn(List.of());
        when(reconciliationService.getCategorizationAccounts()).thenReturn(List.of(expenseAccount));

        mvc.perform(get("/reconcile/rules/from-journal/42").with(user("admin").roles("AUDITOR")))
                .andExpect(status().isOk())
                .andExpect(view().name("reconcile_rules"))
                .andExpect(model().attribute("ruleName", "JL-EXAMPLE - Service fee"))
                .andExpect(model().attribute("matchText", "Service fee"))
                .andExpect(model().attribute("targetAccountId", 2L))
                .andExpect(content().string(containsString("value=\"Service fee\"")))
                .andExpect(content().string(containsString("value=\"2\"")))
                .andExpect(content().string(containsString("selected=\"selected\"")));
    }

    @Test
    void ruleFromJournalLeavesTargetUnselectedWhenThereAreMultipleCounterparts() throws Exception {
        GeneralJournal journal = new GeneralJournal();
        journal.setId(43L);
        journal.setJournalNumber("JL-MULTI");
        journal.setNarrative("Monthly service");
        journal.setStatus(JournalStatus.POSTED);

        JournalEntry bankEntry = new JournalEntry();
        bankEntry.setAccount(bankAccount(1L));
        ChartOfAccount firstTarget = expenseAccount(2L, "Bank fees");
        ChartOfAccount secondTarget = expenseAccount(3L, "Office expenses");
        JournalEntry firstCounterpart = new JournalEntry();
        firstCounterpart.setAccount(firstTarget);
        JournalEntry secondCounterpart = new JournalEntry();
        secondCounterpart.setAccount(secondTarget);
        journal.getEntries().addAll(List.of(bankEntry, firstCounterpart, secondCounterpart));

        when(journalService.getJournalById(43L)).thenReturn(Optional.of(journal));
        when(reconciliationService.getCategorizationRules()).thenReturn(List.of());
        when(reconciliationService.getCategorizationAccounts()).thenReturn(List.of(firstTarget, secondTarget));

        mvc.perform(get("/reconcile/rules/from-journal/43").with(user("admin").roles("AUDITOR")))
                .andExpect(status().isOk())
                .andExpect(model().attribute("targetAccountId", (Object) null))
                .andExpect(model().attribute("sourceCounterpartCount", 2))
                .andExpect(content().string(containsString("multiple active non-bank counterpart accounts")));
    }

    @Test
    void ruleCannotBeCreatedFromAnUnpostedJournal() throws Exception {
        GeneralJournal journal = new GeneralJournal();
        journal.setId(44L);
        journal.setStatus(JournalStatus.DRAFT);
        when(journalService.getJournalById(44L)).thenReturn(Optional.of(journal));

        mvc.perform(get("/reconcile/rules/from-journal/44").with(user("admin").roles("AUDITOR")))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/journals/44"));
    }

    @Test
    void reportDownloadReturnsPdfAsAttachment() throws Exception {
        when(reportPdfService.getPdfReport(31L)).thenReturn(Optional.of(
                new BankReconciliationReportPdfService.PdfReport(
                        "%PDF-test".getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                        "reconciliation-1001-2026-09-30.pdf")));

        mvc.perform(get("/reconcile/sessions/31/report.pdf").with(user("admin").roles("AUDITOR")))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(header().string("Content-Disposition",
                        containsString("filename=\"reconciliation-1001-2026-09-30.pdf\"")));
    }

    @Test
    void finishParsesSelectedEntriesAndDelegatesServerValidation() throws Exception {
        when(reconciliationService.reconcile(
                org.mockito.ArgumentMatchers.eq(1L),
                org.mockito.ArgumentMatchers.eq(LocalDate.of(2026, 1, 31)),
                org.mockito.ArgumentMatchers.eq(new BigDecimal("100.00")),
                org.mockito.ArgumentMatchers.eq(List.of(20L, 21L)),
                org.mockito.ArgumentMatchers.eq(List.of())))
                .thenReturn(session(41L));

        mvc.perform(post("/reconcile/finish")
                        .param("accountId", "1")
                        .param("statementDate", "2026-01-31")
                        .param("statementEndingBalance", "100.00")
                        .param("entryIds", "20", "21")
                        .with(user("admin").roles("AUDITOR"))
                        .with(SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/reconcile/sessions/41/report.pdf"));

        verify(reconciliationService).reconcile(
                org.mockito.ArgumentMatchers.eq(1L),
                org.mockito.ArgumentMatchers.eq(LocalDate.of(2026, 1, 31)),
                org.mockito.ArgumentMatchers.eq(new BigDecimal("100.00")),
                org.mockito.ArgumentMatchers.eq(List.of(20L, 21L)),
                org.mockito.ArgumentMatchers.eq(List.of()));
    }

    private BankReconciliationSession session(Long id) {
        BankReconciliationSession session = new BankReconciliationSession();
        session.setId(id);
        session.setBankAccount(bankAccount(1L));
        session.setStatementDate(LocalDate.of(2026, 9, 30));
        session.setOpeningBalance(new BigDecimal("125.00"));
        session.setTransactionTotal(new BigDecimal("25.00"));
        session.setEndingBalance(new BigDecimal("150.00"));
        session.setCompletedAt(LocalDate.of(2026, 10, 2).atStartOfDay());
        session.setReopenStateCaptured(true);
        return session;
    }

    private ChartOfAccount bankAccount(Long id) {
        ChartOfAccount account = new ChartOfAccount();
        account.setId(id);
        account.setAccountNumber("1001");
        account.setAccountName("Bank");
        account.setCategory(AccountCategory.BANK);
        account.setActive(true);
        return account;
    }

    private ChartOfAccount expenseAccount(Long id, String name) {
        ChartOfAccount account = new ChartOfAccount();
        account.setId(id);
        account.setAccountNumber(String.valueOf(6000 + id));
        account.setAccountName(name);
        account.setCategory(AccountCategory.EXPENSE);
        account.setActive(true);
        return account;
    }
}
