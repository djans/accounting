package com.cogitosum.service;

import com.cogitosum.entity.AccountType;
import com.cogitosum.entity.ChartOfAccount;
import com.cogitosum.repository.ChartOfAccountRepository;
import com.cogitosum.repository.GeneralLedgerRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql=")
@Transactional
@WithMockUser(username = "test-admin@example.test", roles = "ADMIN")
class ChartOfAccountDeactivationPersistenceTest {

    @Autowired
    private ChartOfAccountService accountService;

    @Autowired
    private ChartOfAccountRepository accountRepository;

    @Autowired
    private GeneralLedgerRepository ledgerRepository;

    @Autowired
    private CurrentCompanyContext companyContext;

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void deactivationPersistsAndPreservesAccountReferencedByLedger() {
        Long companyId = companyContext.requireCompanyId();
        ChartOfAccount account = new ChartOfAccount();
        account.setAccountNumber("TEST-" + UUID.randomUUID());
        account.setAccountName("Deactivation persistence test");
        account.setAccountType(AccountType.ASSET);
        account.setDescription("Persistence and FK behavior test");
        account.setActive(true);

        ChartOfAccount saved = accountService.createAccount(account);
        entityManager.flush();
        Long accountId = saved.getId();
        assertTrue(ledgerRepository.findByCompanyIdAndAccountId(companyId, accountId).isPresent());

        accountService.deleteAccount(accountId);
        entityManager.flush();
        entityManager.clear();

        ChartOfAccount persisted = accountRepository.findByIdAndCompanyId(accountId, companyId).orElseThrow();
        assertFalse(persisted.getActive());
        assertTrue(ledgerRepository.findByCompanyIdAndAccountId(companyId, accountId).isPresent());
    }
}
