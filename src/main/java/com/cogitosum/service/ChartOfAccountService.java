package com.cogitosum.service;

import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.entity.AccountCategory;
import com.cogitosum.entity.AccountType;
import com.cogitosum.entity.JournalStatus;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.JournalEntryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class ChartOfAccountService {

    @Autowired
    private ChartOfAccountRepository chartOfAccountRepository;

    @Autowired
    private GeneralLedgerService generalLedgerService;

    @Autowired
    private JournalEntryRepository journalEntryRepository;

    @Autowired
    private CurrentCompanyContext companyContext;

    @Transactional
    public ChartOfAccount createAccount(ChartOfAccount account) {
        Long companyId = companyContext.requireCompanyId();
        normalizeCurrency(account);
        account.setBankStatementAccountIdHash(configuredBankStatementAccountHash(account));
        companyContext.assignCurrentCompany(account);
        account.setParentAccount(resolveParentAccount(account.getParentAccount(), companyId, null));
        ChartOfAccount saved = chartOfAccountRepository.save(account);
        // Every new account gets a matching GL row so journal posting can find it.
        generalLedgerService.createLedgerAccount(saved);
        return saved;
    }

    @Transactional
    public ChartOfAccount updateAccount(Long id, ChartOfAccount account) {
        return updateAccount(id, account, false);
    }

    @Transactional
    public ChartOfAccount updateAccount(Long id, ChartOfAccount account, boolean clearBankStatementAccountId) {
        Long companyId = companyContext.requireCompanyId();
        Optional<ChartOfAccount> existingAccount = chartOfAccountRepository.findByIdAndCompanyId(id, companyId);
        if (existingAccount.isPresent()) {
            ChartOfAccount acc = existingAccount.get();
            normalizeCurrency(account);
            if (account.getAccountNumber() == null || account.getAccountNumber().isBlank()) {
                throw new IllegalArgumentException("Account number is required");
            }
            chartOfAccountRepository.findByCompanyIdAndAccountNumber(companyId, account.getAccountNumber())
                .filter(found -> !found.getId().equals(id))
                .ifPresent(found -> {
                    throw new IllegalArgumentException("Account number already exists: " + account.getAccountNumber());
                });
            acc.setAccountNumber(account.getAccountNumber().trim());
            acc.setAccountName(account.getAccountName());
            acc.setAccountType(account.getAccountType());
            acc.setCategory(account.getCategory());
            acc.setDescription(account.getDescription());
            acc.setActive(account.getActive());
            acc.setParentAccount(resolveParentAccount(account.getParentAccount(), companyId, id));
            acc.setCurrency(account.getCurrency());
            acc.setOpeningBalance(account.getOpeningBalance());
            acc.setOpeningBalanceDate(account.getOpeningBalanceDate());
            if (clearBankStatementAccountId) {
                acc.setBankStatementAccountIdHash(null);
            } else if (account.getBankStatementAccountId() != null
                    && !account.getBankStatementAccountId().isBlank()) {
                acc.setBankStatementAccountIdHash(configuredBankStatementAccountHash(account));
            } else if (account.getCategory() != AccountCategory.BANK) {
                acc.setBankStatementAccountIdHash(null);
            }
            return chartOfAccountRepository.save(acc);
        }
        return null;
    }

    public Optional<ChartOfAccount> getAccountById(Long id) {
        return chartOfAccountRepository.findByIdAndCompanyId(id, companyContext.requireCompanyId());
    }

    public Optional<ChartOfAccount> getAccountByNumber(String accountNumber) {
        return chartOfAccountRepository.findByCompanyIdAndAccountNumber(companyContext.requireCompanyId(), accountNumber);
    }

    public List<ChartOfAccount> getAccountsByType(AccountType accountType) {
        return chartOfAccountRepository.findByCompanyIdAndAccountTypeOrderByAccountNumberAsc(
                companyContext.requireCompanyId(), accountType);
    }

    public List<ChartOfAccount> getActiveAccounts() {
        return chartOfAccountRepository.findByCompanyIdAndIsActiveOrderByAccountNumberAsc(
                companyContext.requireCompanyId(), true);
    }

    public List<ChartOfAccount> getAllAccounts() {
        return chartOfAccountRepository.findAllByCompanyIdOrderByAccountNumberAsc(companyContext.requireCompanyId());
    }

    /**
     * Natural-side balance of each account on a given date: the configured opening balance
     * (when it is dated on or before that date) plus posted journal activity and reversals after it.
     */
    @Transactional(readOnly = true)
    public Map<Long, BigDecimal> getBalancesAsOf(List<ChartOfAccount> accounts, LocalDate asOf) {
        Map<Long, BigDecimal[]> totals = new HashMap<>();
        for (Object[] row : journalEntryRepository.sumLedgerDebitCreditByAccountThroughDate(
                companyContext.requireCompanyId(),
                List.of(JournalStatus.POSTED, JournalStatus.REVERSED), asOf)) {
            totals.put((Long) row[0], new BigDecimal[]{(BigDecimal) row[1], (BigDecimal) row[2]});
        }
        Map<Long, BigDecimal> balances = new HashMap<>();
        for (ChartOfAccount account : accounts) {
            BigDecimal opening = account.getOpeningBalance() == null
                    || (account.getOpeningBalanceDate() != null && account.getOpeningBalanceDate().isAfter(asOf))
                    ? BigDecimal.ZERO
                    : account.getOpeningBalance();
            BigDecimal[] sums = totals.getOrDefault(account.getId(), new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            BigDecimal activity = switch (account.getAccountType()) {
                case ASSET, EXPENSE, CONTRA_LIABILITY -> sums[0].subtract(sums[1]);
                case LIABILITY, EQUITY, REVENUE, CONTRA_ASSET -> sums[1].subtract(sums[0]);
            };
            balances.put(account.getId(), opening.add(activity));
        }
        return balances;
    }

    @Transactional
    public void deleteAccount(Long id) {
        chartOfAccountRepository.findByIdAndCompanyId(id, companyContext.requireCompanyId())
                .ifPresent(account -> {
                    account.setActive(false);
                    chartOfAccountRepository.save(account);
                });
    }

    private ChartOfAccount resolveParentAccount(ChartOfAccount parent, Long companyId, Long accountId) {
        if (parent == null) {
            return null;
        }
        if (parent.getId() == null) {
            throw new IllegalArgumentException("Parent account is invalid");
        }
        ChartOfAccount resolved = chartOfAccountRepository.findByIdAndCompanyId(parent.getId(), companyId)
                .orElseThrow(() -> new IllegalArgumentException("Parent account not found"));
        java.util.Set<Long> visited = new java.util.HashSet<>();
        ChartOfAccount ancestor = resolved;
        while (ancestor != null && ancestor.getId() != null && visited.add(ancestor.getId())) {
            if (ancestor.getId().equals(accountId)) {
                throw new IllegalArgumentException("Parent account would create a cycle");
            }
            ancestor = ancestor.getParentAccount();
        }
        return resolved;
    }

    private void normalizeCurrency(ChartOfAccount account) {
        String currency = account.getCurrency();
        if (currency == null || currency.isBlank()) {
            account.setCurrency("CAD");
            return;
        }
        if (!"CAD".equalsIgnoreCase(currency.trim())) {
            throw new IllegalArgumentException("Only CAD accounts are supported");
        }
        account.setCurrency("CAD");
    }

    private String configuredBankStatementAccountHash(ChartOfAccount account) {
        String accountId = account.getBankStatementAccountId();
        if (accountId == null || accountId.isBlank()) {
            return null;
        }
        if (account.getCategory() != AccountCategory.BANK) {
            throw new IllegalArgumentException("Only bank accounts can have a statement account identifier");
        }
        String cleaned = accountId.trim();
        if (cleaned.length() > 255) {
            throw new IllegalArgumentException("The statement account identifier cannot exceed 255 characters");
        }
        return BankStatementAccountIdentity.hash(cleaned);
    }
}
