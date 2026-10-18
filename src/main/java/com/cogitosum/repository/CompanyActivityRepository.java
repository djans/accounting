package com.cogitosum.repository;

public interface CompanyActivityRepository {

    ActivityCounts findActivityCounts(Long companyId);

    BankReconciliationCounts findBankReconciliationCounts(Long companyId);

    void resetActivity(Long companyId);

    void resetBankReconciliation(Long companyId);

    record ActivityCounts(
            long invoices,
            long creditNotes,
            long customerPayments,
            long bills,
            long vendorPayments,
            long cheques,
            long creditCardCharges,
            long transfers,
            long journals,
            long taxFilingPeriods,
            long fiscalYears,
            long importedBankTransactions,
            long reconciliationSessions,
            long investmentSnapshots,
            long investmentTransfers) {

        public long total() {
            return invoices + creditNotes + customerPayments + bills + vendorPayments + cheques
                    + creditCardCharges + transfers + journals + taxFilingPeriods + fiscalYears
                    + importedBankTransactions + reconciliationSessions + investmentSnapshots
                    + investmentTransfers;
        }
    }

    record BankReconciliationCounts(long importedBankTransactions, long reconciliationSessions) {
    }
}
