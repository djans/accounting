package com.cogitosum.controller;

import com.cogitosum.dto.GeneralJournalDTO;
import com.cogitosum.dto.JournalEntryDTO;
import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.service.GeneralJournalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GeneralJournalControllerTest {

    private GeneralJournalService journalService;
    private GeneralJournalController controller;

    @BeforeEach
    void setUp() {
        journalService = mock(GeneralJournalService.class);
        controller = new GeneralJournalController();
        ReflectionTestUtils.setField(controller, "generalJournalService", journalService);
    }

    @Test
    void apiCreationIgnoresEveryRequestedStatusAndDoesNotAcceptJournalNumbers() {
        when(journalService.createManualJournal(any(GeneralJournal.class))).thenAnswer(invocation -> {
            GeneralJournal journal = invocation.getArgument(0);
            assertEquals(null, journal.getStatus());
            assertEquals(null, journal.getId());
            assertEquals(null, journal.getJournalNumber());
            journal.setId(91L);
            journal.setJournalNumber("JL-91");
            journal.setStatus(JournalStatus.DRAFT);
            return journal;
        });

        for (JournalStatus requestedStatus : JournalStatus.values()) {
            GeneralJournalDTO request = request();
            request.setStatus(requestedStatus.name());
            request.setId(4L);
            request.setJournalNumber("CLIENT-SUPPLIED");

            ResponseEntity<GeneralJournalDTO> response = controller.createJournal(request);

            assertEquals(201, response.getStatusCode().value());
            assertEquals("DRAFT", response.getBody().getStatus());
            assertEquals(91L, response.getBody().getId());
        }
    }

    @Test
    void apiResponsesAreDtoJsonWithoutEntityBackReferences() throws Exception {
        GeneralJournal journal = new GeneralJournal();
        journal.setId(3L);
        journal.setJournalNumber("JL-3");
        journal.setNarrative("Opening");
        journal.setStatus(JournalStatus.POSTED);
        when(journalService.getJournalById(3L)).thenReturn(Optional.of(journal));

        ResponseEntity<GeneralJournalDTO> response = controller.getJournalById(3L);
        String json = new ObjectMapper().writeValueAsString(response.getBody());

        assertEquals(200, response.getStatusCode().value());
        assertFalse(json.contains("\"journal\":"));
        assertFalse(json.contains("\"company\":"));
        assertEquals("POSTED", response.getBody().getStatus());
    }

    @Test
    void postUsesTheAuthenticatedActorInsteadOfARequestParameter() {
        GeneralJournal posted = new GeneralJournal();
        posted.setId(12L);
        posted.setStatus(JournalStatus.POSTED);
        Authentication authentication = authenticatedAs("accountant@example.test");
        when(journalService.postJournal(12L, "accountant@example.test")).thenReturn(posted);

        ResponseEntity<GeneralJournalDTO> response = controller.postJournal(12L, authentication);

        assertEquals(200, response.getStatusCode().value());
        verify(journalService).postJournal(12L, "accountant@example.test");
    }

    @Test
    void apiRejectsGenericReversalOfSourceLinkedJournals() {
        GeneralJournal source = new GeneralJournal();
        source.setReference("INVOICE-12");
        when(journalService.getJournalById(12L)).thenReturn(Optional.of(source));
        when(journalService.isDirectlyEntered(source)).thenReturn(false);

        assertEquals(400, controller.reverseJournal(12L, "Correction", authenticatedAs("user"))
                .getStatusCode().value());
        verify(journalService, never()).reverseJournal(any(), any(), any(), any());
    }

    private GeneralJournalDTO request() {
        GeneralJournalDTO request = new GeneralJournalDTO();
        request.setJournalDate(LocalDate.of(2026, 12, 1));
        request.setNarrative("Test journal");
        JournalEntryDTO debit = new JournalEntryDTO();
        debit.setAccountId(101L);
        debit.setDebit(new java.math.BigDecimal("10.00"));
        debit.setCredit(java.math.BigDecimal.ZERO);
        JournalEntryDTO credit = new JournalEntryDTO();
        credit.setAccountId(102L);
        credit.setDebit(java.math.BigDecimal.ZERO);
        credit.setCredit(new java.math.BigDecimal("10.00"));
        request.setEntries(List.of(debit, credit));
        return request;
    }

    private Authentication authenticatedAs(String name) {
        Authentication authentication = mock(Authentication.class);
        when(authentication.isAuthenticated()).thenReturn(true);
        when(authentication.getName()).thenReturn(name);
        return authentication;
    }
}
