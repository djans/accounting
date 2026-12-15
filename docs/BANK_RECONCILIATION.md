# Bank statement import and categorization

From **Reconcile / bank account**, upload a UTF-8 CSV, OFX, or QFX statement.
CSV continues to use the existing `Date,Description,Amount[,Reference]` import
format. OFX/QFX supports OFX 1.x SGML and OFX 2.x XML bank statement
transactions; dates, signed amounts, FITIDs, payee names, and memos are read.
Malformed, unsupported, empty, or partially invalid statements are rejected
before any transaction is saved. XML parsing disables DTDs and external entity
resolution. Non-CAD statements are rejected. An omitted currency marker is
accepted as CAD because this application supports CAD only.

For a bank account that must be matched to a particular OFX/QFX source, edit
the chart-of-accounts entry and configure its statement account identifier
(OFX `ACCTID`). The identifier is stored only as a SHA-256 hash and is not
displayed after saving. When configured, an import must contain the exact same
identifier; an absent or different source identifier rejects the entire file.
If no identifier is configured, importing remains possible but the source
account is not verified. CSV imports do not use this OFX/QFX identity check.

Imports are company- and bank-account-scoped. The source-file SHA-256 prevents
reimporting an identical file, while a stable row hash prevents reimporting
transactions across differently formatted files. OFX/QFX FITIDs are used as
stable row identity when present; without a FITID the transaction's date,
description, amount, and reference are hashed. Duplicate rows within a file
reject the entire import.

Use **Manage categorization rules** to match case-insensitive text contained
in a transaction description or reference. The matching active rule with the
smallest priority number wins, with rule ID breaking ties. Target accounts
must be active, belong to the current company, and cannot be bank accounts. Suggestions
are informational only and remain unreviewed until explicitly confirmed in
the account's imported-transactions list; imports do not post journal entries.

From a posted journal detail with exactly one bank-account line, use **Create a
bank categorization rule from this journal** to open the rule form with a
suggested name, match text, and (when there is one active non-bank counterpart)
target account. Review the suggestions before saving. If the journal has several
counterpart accounts, select the appropriate target manually; one rule suggests
only one target account.

Imported statement transactions and ledger journal entries are displayed
separately. Match each imported transaction to one posted, uncleared journal
entry for the same bank account and exact signed amount. A journal entry can
match only one imported transaction. Unmatched statement transactions remain
visible but cannot be included in a completed reconciliation; they do not
automatically create accounting entries. This keeps bank fees and other
unrecorded activity from silently changing the ledger.

Select matched statement transactions and/or their journal entries in the
reconciliation form. Selecting both a transaction and its matched entry counts
the entry only once. The reconciliation records the imported transaction's
session and the linked journal entry in the report. Statements must be
completed in chronological order, and a selected transaction must not be dated
after its statement. The opening balance is taken from the latest completed
statement on or before the selected statement date, or from the account's
opening balance when no earlier statement exists.

## Reopening a completed reconciliation

Only an `ADMIN` or `ACCOUNTANT` can reopen the latest completed reconciliation
for a bank account, and a reason is required. Reopening is refused if the
session predates source-state capture or if any included journal entry,
imported statement transaction, or linked payment/check has changed since
completion. A successful reopening restores the recorded prior payment/check
statuses, unlinks the imported transactions, and clears the journal entries so
they can be reconciled again. The old session and report remain in the history
as `REOPENED`; they are not overwritten. Legacy sessions are shown as
completed, but cannot be reopened because their prior source statuses were not
recorded.
