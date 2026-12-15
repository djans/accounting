package com.cogitosum.web;

import com.cogitosum.config.DatabaseSchemaLoginSuccessHandler;
import com.cogitosum.config.PasswordEncoderConfig;
import com.cogitosum.config.SecurityConfig;
import com.cogitosum.entity.FiscalYear;
import com.cogitosum.entity.FiscalYearAuditEvent;
import com.cogitosum.entity.FiscalYearAuditEventType;
import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.JournalEntry;
import com.cogitosum.entity.UserRole;
import com.cogitosum.service.AppUserDetailsService;
import com.cogitosum.service.CompanyService;
import com.cogitosum.service.CurrentCompanyContext;
import com.cogitosum.service.FiscalYearCloseService;
import com.cogitosum.service.FiscalYearService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.Optional;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {
        CompanyWebController.class,
        FiscalYearWebController.class,
        com.cogitosum.controller.FiscalYearController.class
})
@AutoConfigureMockMvc
@Import({SecurityConfig.class, PasswordEncoderConfig.class})
class AccountingSettingsAuthorizationWebTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CompanyService companyService;

    @MockitoBean
    private CurrentCompanyContext companyContext;

    @MockitoBean
    private FiscalYearService fiscalYearService;

    @MockitoBean
    private FiscalYearCloseService fiscalYearCloseService;

    @MockitoBean
    private AppUserDetailsService appUserDetailsService;

    @MockitoBean
    private DatabaseSchemaLoginSuccessHandler loginSuccessHandler;

    @MockitoBean
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void provideCompanyMembershipRoles() {
        when(companyContext.currentMembershipRole()).thenAnswer(invocation -> {
            String username = SecurityContextHolder.getContext().getAuthentication().getName();
            return switch (username) {
                case "admin" -> Optional.of(UserRole.ADMIN);
                case "accountant" -> Optional.of(UserRole.ACCOUNTANT);
                case "bookkeeper" -> Optional.of(UserRole.BOOKKEEPER);
                default -> Optional.of(UserRole.AUDITOR);
            };
        });
        when(companyContext.isSuperAdmin()).thenReturn(false);
    }

    @Test
    void companySettingsRequireCompanyAdminMembershipEvenIfRequestClaimsAdmin() throws Exception {
        mockMvc.perform(post("/companies/10/posted-journal-editing")
                        .param("enabled", "true")
                        .with(user("accountant").roles("ADMIN"))
                        .with(csrf()))
                .andExpect(status().isForbidden());

        verify(companyService, never()).setPostedJournalEditingEnabled(10L, true);
    }

    @Test
    void companyAdminCanUpdateCompanySettings() throws Exception {
        mockMvc.perform(post("/companies/10/posted-journal-editing")
                        .param("enabled", "true")
                        .with(user("admin").roles("AUDITOR"))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/companies"));

        verify(companyService).setPostedJournalEditingEnabled(10L, true);
    }

    @Test
    void accountantCanCloseFiscalYearThroughWebRoute() throws Exception {
        mockMvc.perform(post("/fiscal/7/close")
                        .with(user("accountant").roles("AUDITOR"))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/fiscal/7"));

        verify(fiscalYearCloseService).close(7L);
    }

    @Test
    void closeApiIgnoresUserSuppliedActorAndUsesAuthorizedPrincipalPath() throws Exception {
        when(fiscalYearCloseService.close(7L)).thenReturn(new FiscalYear());

        mockMvc.perform(put("/api/fiscal-years/7/close")
                        .param("postedBy", "forged-user")
                        .with(user("accountant").roles("AUDITOR"))
                        .with(csrf()))
                .andExpect(status().isOk());

        verify(fiscalYearCloseService).close(7L);
    }

    @Test
    void bookkeeperCannotCloseOrReopenFiscalYear() throws Exception {
        mockMvc.perform(post("/fiscal/7/close")
                        .with(user("bookkeeper").roles("ADMIN"))
                        .with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/fiscal-years/7/reopen")
                        .with(user("bookkeeper").roles("ADMIN"))
                        .with(csrf()))
                .andExpect(status().isForbidden());

        verify(fiscalYearCloseService, never()).close(7L);
        verify(fiscalYearCloseService, never()).reopen(7L);
    }

    @Test
    void fiscalYearApiUsesNarrowCreateRequestAndCycleSafeResponseDtos() throws Exception {
        FiscalYear created = new FiscalYear();
        created.setId(42L);
        created.setLabel("FY 2025");
        created.setStartDate(LocalDate.of(2025, 1, 1));
        created.setEndDate(LocalDate.of(2025, 12, 31));
        created.setStatus(com.cogitosum.entity.FiscalYearStatus.OPEN);
        when(fiscalYearService.createFiscalYear(
                "FY 2025", LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31))).thenReturn(created);

        mockMvc.perform(post("/api/fiscal-years")
                        .contentType("application/json")
                        .content("""
                                {"label":"FY 2025","startDate":"2025-01-01","endDate":"2025-12-31"}
                                """)
                        .with(user("accountant").roles("AUDITOR"))
                        .with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.closingJournal").doesNotExist());

        FiscalYear closed = new FiscalYear();
        closed.setId(7L);
        closed.setStatus(com.cogitosum.entity.FiscalYearStatus.CLOSED);
        GeneralJournal journal = new GeneralJournal();
        journal.setId(70L);
        journal.setJournalNumber("JL-70");
        journal.setNarrative("Year-end close");
        JournalEntry entry = new JournalEntry();
        entry.setJournal(journal);
        journal.getEntries().add(entry);
        closed.setClosingJournal(journal);
        when(fiscalYearService.getById(7L)).thenReturn(Optional.of(closed));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/fiscal-years/7")
                        .with(user("accountant").roles("AUDITOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.closingJournal.journalNumber").value("JL-70"))
                .andExpect(jsonPath("$.closingJournal.entries").doesNotExist());
    }

    @Test
    void fiscalYearHistoryApiReturnsCycleSafeAuditDtos() throws Exception {
        FiscalYearAuditEvent event = new FiscalYearAuditEvent();
        event.setEventType(FiscalYearAuditEventType.REOPENED);
        event.setEventDate(LocalDate.of(2026, 12, 31));
        event.setOccurredAt(LocalDateTime.of(2027, 1, 2, 10, 30));
        event.setActor("accountant@example.test");
        event.setFiscalYearLabel("FY 2026");
        event.setFiscalYearStartDate(LocalDate.of(2026, 1, 1));
        event.setFiscalYearEndDate(LocalDate.of(2026, 12, 31));
        event.setNetIncome(new BigDecimal("1250.00"));
        event.setJournalNumber("JL-70");
        when(fiscalYearService.getAuditHistory(7L)).thenReturn(List.of(event));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/fiscal-years/7/history")
                        .with(user("accountant").roles("AUDITOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].eventType").value("REOPENED"))
                .andExpect(jsonPath("$[0].actor").value("accountant@example.test"))
                .andExpect(jsonPath("$[0].journalNumber").value("JL-70"));
    }
}
