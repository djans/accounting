package com.cogitosum.service;

import com.cogitosum.entity.*;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.FiscalYearAuditEventRepository;
import com.cogitosum.repository.FiscalYearRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Clôture d'exercice : vire les soldes des comptes de résultats (REVENUE/EXPENSE) vers
 * les bénéfices non répartis (3100) au moyen d'une écriture de clôture, puis verrouille
 * l'exercice. La réouverture contrepasse l'écriture.
 *
 */
@Service
public class FiscalYearCloseService {

    public static final String RETAINED_EARNINGS = "3100"; // Bénéfices non répartis

    @Autowired
    private FiscalYearRepository fiscalYearRepository;

    @Autowired
    private FiscalYearAuditEventRepository auditEventRepository;

    @Autowired
    private ChartOfAccountRepository accountRepository;

    @Autowired
    private GeneralJournalService journalService;

    @Autowired
    private AccountingReportService reportService;

    @Autowired
    private CurrentCompanyContext companyContext;

    @Transactional
    public FiscalYear close(Long fiscalYearId) {
        String postedBy = authorizedActor();
        Long companyId = companyContext.requireCompanyId();
        FiscalYear fy = fiscalYearRepository.findLockedByIdAndCompanyId(fiscalYearId, companyId)
            .orElseThrow(() -> new IllegalArgumentException("Fiscal year not found: " + fiscalYearId));
        if (fy.getStatus() == FiscalYearStatus.CLOSED) {
            throw new IllegalStateException("L'exercice est déjà clôturé");
        }

        if (fy.getStartDate() == null || fy.getEndDate() == null
                || fy.getStartDate().isAfter(fy.getEndDate())) {
            throw new IllegalStateException("L'exercice doit avoir une plage de dates valide");
        }

        var reports = reportService.getFinancialReports(fy.getStartDate(), fy.getEndDate(), fy.getEndDate());
        Object trialBalanceReport = reports.get("trialBalanceBeforeClose");
        if (!(trialBalanceReport instanceof java.util.Map<?, ?> trialBalance)
                || !Boolean.TRUE.equals(trialBalance.get("balanced"))) {
            throw new IllegalStateException("La balance de vérification n'est pas équilibrée — clôture impossible");
        }

        var incomeBalances = reportService.getIncomeAccountBalances(fy.getStartDate(), fy.getEndDate());

        List<JournalEntry> entries = new ArrayList<>();
        int line = 1;
        BigDecimal totalRevenue = BigDecimal.ZERO;
        BigDecimal totalExpenses = BigDecimal.ZERO;

        // Dr each revenue account by its (credit-normal) balance to zero it out.
        for (ChartOfAccount acct : accountRepository.findByCompanyIdAndAccountTypeOrderByAccountNumberAsc(
                companyId, AccountType.REVENUE)) {
            BigDecimal bal = incomeBalances.getOrDefault(acct.getId(), BigDecimal.ZERO);
            if (bal.signum() == 0) continue;
            requireActiveClosingAccount(acct);
            entries.add(bal.signum() > 0
                    ? entry(acct, bal, BigDecimal.ZERO, "Clôture — " + acct.getAccountName(), line++)
                    : entry(acct, BigDecimal.ZERO, bal.negate(), "Clôture — " + acct.getAccountName(), line++));
            totalRevenue = totalRevenue.add(bal);
        }
        // Cr each expense account by its (debit-normal) balance to zero it out.
        for (ChartOfAccount acct : accountRepository.findByCompanyIdAndAccountTypeOrderByAccountNumberAsc(
                companyId, AccountType.EXPENSE)) {
            BigDecimal bal = incomeBalances.getOrDefault(acct.getId(), BigDecimal.ZERO);
            if (bal.signum() == 0) continue;
            requireActiveClosingAccount(acct);
            entries.add(bal.signum() > 0
                    ? entry(acct, BigDecimal.ZERO, bal, "Clôture — " + acct.getAccountName(), line++)
                    : entry(acct, bal.negate(), BigDecimal.ZERO, "Clôture — " + acct.getAccountName(), line++));
            totalExpenses = totalExpenses.add(bal);
        }

        BigDecimal netIncome = totalRevenue.subtract(totalExpenses);
        ChartOfAccount retainedEarnings = null;
        if (netIncome.signum() > 0) {
            retainedEarnings = lookupRetainedEarnings();
            entries.add(entry(retainedEarnings, BigDecimal.ZERO, netIncome, "Résultat net viré aux BNR", line++));
        } else if (netIncome.signum() < 0) {
            retainedEarnings = lookupRetainedEarnings();
            entries.add(entry(retainedEarnings, netIncome.negate(), BigDecimal.ZERO, "Perte nette virée aux BNR", line++));
        }

        if (!entries.isEmpty()) {
            GeneralJournal jl = new GeneralJournal();
            // Dated on the last day of the exercise; posted while the year is still OPEN.
            jl.setJournalDate(fy.getEndDate());
            jl.setNarrative("Clôture de l'exercice " + fy.getLabel());
            jl.setReference("FY-CLOSE-" + fy.getId());
            jl.setEntries(entries);

            GeneralJournal saved = journalService.createJournal(jl);
            GeneralJournal posted = journalService.postJournal(saved.getId(), postedBy);
            fy.setClosingJournal(posted);
        }

        fy.setNetIncome(netIncome);
        fy.setStatus(FiscalYearStatus.CLOSED);
        fy.setClosedDate(LocalDate.now());
        fy.setClosedBy(postedBy);
        FiscalYear closed = fiscalYearRepository.save(fy);
        recordAuditEvent(closed, FiscalYearAuditEventType.CLOSED, postedBy, LocalDate.now(), netIncome,
                closed.getClosingJournal() == null ? null : closed.getClosingJournal().getJournalNumber());
        return closed;
    }

    @Transactional
    public FiscalYear reopen(Long fiscalYearId) {
        String reopenedBy = authorizedActor();
        Long companyId = companyContext.requireCompanyId();
        FiscalYear fy = fiscalYearRepository.findLockedByIdAndCompanyId(fiscalYearId, companyId)
            .orElseThrow(() -> new IllegalArgumentException("Fiscal year not found: " + fiscalYearId));
        if (fy.getStatus() != FiscalYearStatus.CLOSED) {
            throw new IllegalStateException("Seul un exercice clôturé peut être rouvert");
        }

        // Unlock first so the reversal journal is allowed to post into the period.
        fy.setStatus(FiscalYearStatus.OPEN);
        fiscalYearRepository.save(fy);

        BigDecimal closedNetIncome = fy.getNetIncome();
        String reversalNumber = null;
        if (fy.getClosingJournal() != null) {
            GeneralJournal reversal = journalService.reverseJournal(fy.getClosingJournal().getId(),
                "Réouverture de l'exercice " + fy.getLabel(), fy.getEndDate(), reopenedBy);
            if (reversal == null) {
                throw new IllegalStateException("The closing journal could not be found for reversal");
            }
            reversalNumber = reversal.getJournalNumber();
        } else if (closedNetIncome != null && closedNetIncome.signum() != 0) {
            throw new IllegalStateException("The closing journal is missing for a non-zero fiscal-year result");
        }
        recordAuditEvent(fy, FiscalYearAuditEventType.REOPENED, reopenedBy, LocalDate.now(),
                closedNetIncome, reversalNumber);
        fy.setClosingJournal(null);
        fy.setClosedDate(null);
        fy.setClosedBy(null);
        fy.setNetIncome(null);
        return fiscalYearRepository.save(fy);
    }

    private JournalEntry entry(ChartOfAccount acct, BigDecimal debit, BigDecimal credit, String desc, int line) {
        JournalEntry e = new JournalEntry();
        e.setAccount(acct);
        e.setDebit(debit);
        e.setCredit(credit);
        e.setDescription(desc);
        e.setLineNumber(line);
        return e;
    }

    private ChartOfAccount lookupRetainedEarnings() {
        ChartOfAccount account = accountRepository.findByCompanyIdAndAccountNumber(
                        companyContext.requireCompanyId(), RETAINED_EARNINGS)
                .orElseThrow(() -> new IllegalStateException(
                        "Required retained-earnings account not found: " + RETAINED_EARNINGS));
        if (!Boolean.TRUE.equals(account.getActive())) {
            throw new IllegalStateException("The retained-earnings account must be active before closing");
        }
        if (account.getAccountType() != AccountType.EQUITY) {
            throw new IllegalStateException("The retained-earnings account must have type EQUITY");
        }
        return account;
    }

    private void requireActiveClosingAccount(ChartOfAccount account) {
        if (!Boolean.TRUE.equals(account.getActive())) {
            throw new IllegalStateException("Account " + account.getAccountNumber()
                    + " has a fiscal-year balance but is inactive; reactivate it before closing");
        }
    }

    private void recordAuditEvent(FiscalYear fiscalYear, FiscalYearAuditEventType eventType, String actor,
                                  LocalDate eventDate, BigDecimal netIncome, String journalNumber) {
        FiscalYearAuditEvent event = new FiscalYearAuditEvent();
        event.setCompany(fiscalYear.getCompany());
        event.setFiscalYear(fiscalYear);
        event.setEventType(eventType);
        event.setEventDate(eventDate);
        event.setActor(actor);
        event.setFiscalYearLabel(fiscalYear.getLabel());
        event.setFiscalYearStartDate(fiscalYear.getStartDate());
        event.setFiscalYearEndDate(fiscalYear.getEndDate());
        event.setNetIncome(netIncome);
        event.setJournalNumber(journalNumber);
        auditEventRepository.save(event);
    }

    private String authorizedActor() {
        UserRole role = companyContext.requireCurrentRole();
        if (role != UserRole.ADMIN && role != UserRole.ACCOUNTANT) {
            throw new AccessDeniedException("Only company administrators and accountants can close or reopen a fiscal year");
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getName())) {
            throw new AccessDeniedException("An authenticated user is required to close or reopen a fiscal year");
        }
        return authentication.getName();
    }
}
