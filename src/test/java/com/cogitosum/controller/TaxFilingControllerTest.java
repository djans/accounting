package com.cogitosum.controller;

import com.cogitosum.dto.TaxFilingPeriodDTO;
import com.cogitosum.dto.TaxFilingSettlementDTO;
import com.cogitosum.entity.TaxFilingPeriod;
import com.cogitosum.entity.TaxFilingStatus;
import com.cogitosum.entity.TaxFilingSettlementType;
import com.cogitosum.service.TaxFilingService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(TaxFilingController.class)
class TaxFilingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TaxFilingService taxFilingService;

    @Test
    void filedPeriodEndpointSerializesDtoAndSettlementHistoryWithoutEntityCycles() throws Exception {
        when(taxFilingService.getApiPeriod(1L)).thenReturn(Optional.of(periodDto()));

        mockMvc.perform(get("/api/tax-filings/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.agencyCode").value("CRA"))
                .andExpect(jsonPath("$.status").value("FILED"))
                .andExpect(jsonPath("$.settlements[0].type").value("PAYMENT"))
                .andExpect(jsonPath("$.settlements[0].bankAccountNumber").value("1000"))
                .andExpect(jsonPath("$.settlements[0].journalId").value(12));
    }

    @Test
    @WithMockUser(username = "authenticated-tax-filer")
    void filingApiUsesAuthenticatedActorInsteadOfCallerSuppliedActor() throws Exception {
        TaxFilingPeriod period = new TaxFilingPeriod();
        period.setId(1L);
        when(taxFilingService.file(1L, "authenticated-tax-filer")).thenReturn(period);
        when(taxFilingService.getApiPeriod(1L)).thenReturn(Optional.of(periodDto()));

        mockMvc.perform(post("/api/tax-filings/1/file")
                        .principal(authenticatedPrincipal("authenticated-tax-filer"))
                        .contentType(APPLICATION_JSON)
                        .content("{\"postedBy\":\"forged-user\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FILED"));

        verify(taxFilingService).file(1L, "authenticated-tax-filer");
    }

    private UsernamePasswordAuthenticationToken authenticatedPrincipal(String username) {
        return new UsernamePasswordAuthenticationToken(username, "not-used", List.of());
    }

    private TaxFilingPeriodDTO periodDto() {
        return new TaxFilingPeriodDTO(
                1L,
                2L,
                "CRA",
                "Canada Revenue Agency",
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 1, 31),
                TaxFilingStatus.FILED,
                new BigDecimal("25.00"),
                new BigDecimal("5.00"),
                new BigDecimal("20.00"),
                LocalDate.of(2026, 2, 1),
                null,
                11L,
                null,
                List.of(new TaxFilingSettlementDTO(
                        3L,
                        TaxFilingSettlementType.PAYMENT,
                        new BigDecimal("4.00"),
                        LocalDate.of(2026, 2, 2),
                        "1000",
                        12L,
                        "authenticated-tax-filer")));
    }
}
