package com.cogitosum.service;

import com.cogitosum.entity.FiscalYear;
import com.cogitosum.entity.FiscalYearStatus;
import com.cogitosum.entity.GeneralJournal;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.repository.FiscalYearRepository;
import com.cogitosum.repository.FiscalYearAuditEventRepository;
import com.cogitosum.repository.GeneralJournalRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql=")
@WithMockUser(username = "test-admin@example.test", roles = "ADMIN")
class FiscalYearReopenRollbackIntegrationTest {

    @Autowired private CurrentCompanyContext companyContext;
    @Autowired private FiscalYearService fiscalYearService;
    @Autowired private FiscalYearCloseService fiscalYearCloseService;
    @Autowired private FiscalYearRepository fiscalYearRepository;
    @Autowired private FiscalYearAuditEventRepository auditEventRepository;
    @Autowired private GeneralJournalRepository journalRepository;

    @MockitoBean
    private GeneralJournalService journalService;

    @Test
    void failedClosingEntryReversalRollsBackFiscalYearReopen() {
        Long companyId = companyContext.requireCompanyId();
        LocalDate start = LocalDate.of(2098, 1, 1);
        LocalDate end = LocalDate.of(2098, 12, 31);
        FiscalYear fiscalYear = new FiscalYear();
        fiscalYear.setLabel("Test FY reopen rollback 2098");
        fiscalYear.setStartDate(start);
        fiscalYear.setEndDate(end);
        fiscalYear = fiscalYearService.createFiscalYear(fiscalYear);

        GeneralJournal closingJournal = new GeneralJournal();
        closingJournal.setCompany(companyContext.requireCompany());
        closingJournal.setJournalNumber("FY-ROLLBACK-CLOSE");
        closingJournal.setJournalDate(end);
        closingJournal.setNarrative("Rollback fixture");
        closingJournal.setStatus(JournalStatus.POSTED);
        closingJournal = journalRepository.save(closingJournal);

        fiscalYear.setStatus(FiscalYearStatus.CLOSED);
        fiscalYear.setClosedDate(end);
        fiscalYear.setClosedBy("closer");
        fiscalYear.setClosingJournal(closingJournal);
        fiscalYearRepository.save(fiscalYear);
        Long fiscalYearId = fiscalYear.getId();
        Long closingJournalId = closingJournal.getId();

        when(journalService.reverseJournal(
                closingJournalId, "Réouverture de l'exercice Test FY reopen rollback 2098",
                end, "test-admin@example.test"))
                .thenThrow(new IllegalStateException("reversal posting failed"));

        assertThrows(IllegalStateException.class, () -> fiscalYearCloseService.reopen(fiscalYearId));

        FiscalYear persisted = fiscalYearRepository.findByIdAndCompanyId(fiscalYearId, companyId).orElseThrow();
        assertEquals(FiscalYearStatus.CLOSED, persisted.getStatus());
        assertEquals(end, persisted.getClosedDate());
        assertEquals("closer", persisted.getClosedBy());
        assertEquals(closingJournalId, persisted.getClosingJournal().getId());
        assertEquals(0, auditEventRepository
                .findByFiscalYearIdAndCompanyIdOrderByOccurredAtDescIdDesc(fiscalYearId, companyId).size());
    }
}
