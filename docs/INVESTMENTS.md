# Investment accounts and valuations

The Investments module keeps investment account details, dated position
valuations, and an auditable record of account-to-account transfers. It is a
portfolio tracking view; it does not create general-ledger entries. Record
any required Canadian accounting entries separately using the applicable
accounts and tax treatment.

## Accounts

Create one investment account for each custodian account. The account number
is used to associate CSV rows with the configured account, so it must match
the statement exactly. Account numbers are unique within a company. Each
account has its own currency; the dashboard does not add or chart balances in
different currencies together, and it does not apply an exchange rate.

## Position valuations

The positions page accepts manual positions and CSV statements of positions
already held. Importing a statement records its rows as the account's dated
portfolio positions; it does not require entering each holding as a purchase
transaction. The page displays the positions from each account's latest
snapshot, while older snapshots remain available in the history. Only one
snapshot per account and date is allowed; a duplicate import is rejected
rather than silently replacing history.

For an institution configured as a bank, manual entry is reduced to the
account balance and its date. Other institution types continue to use
individual security-position fields for manual snapshots.

The supplied `MULTI_20261018.csv` is a semicolon-delimited position/valuation
file. It includes the account number, currency, symbol, description, quantity,
average unit cost, acquisition value, market price, daily change, market
value, accrued interest, unrealized gain, and borrowing value. The file has no
valuation-date column, so the importer requires the user to select its
statement date. UTF-8 and Windows-1252 encodings are supported.

The dashboard shows the latest saved market value and the unrealized gain or
loss (market value less acquisition value) for each account, plus a total for
each currency. The chart can plot an individual account or a currency total.
For a currency total, each account's latest value is carried forward to later
snapshot dates after its first snapshot, until that account has another
snapshot. Different currencies are never combined, and no exchange rate is
applied. These values are observations, not a transaction-based rate of
return: the file cannot establish cash flows, historical purchases or sales,
dividends, interest, fees, or earlier transfers. Accrued interest and market
values are retained as reported. The dashboard's period selector reports the
absolute and percentage change in market value, not an investment return. It
is offered only for periods supported by the selected history and uses the
latest valuation on or before the requested start date and the latest
available valuation for the end date.

## Transfers and audit history

Transfers are entered separately from valuations and appear in the shared
history. Snapshot entries in the history can be expanded to inspect their
saved positions and, for CSV imports, the source filename. Both accounts must
belong to the current company and use the same currency. A transfer may
optionally identify a security and quantity for an in-kind transfer. Recording
a transfer does not rewrite position snapshots or post an accounting entry;
save a later valuation snapshot to reflect the resulting holdings.

The company activity reset removes valuation snapshots, their position rows,
and investment transfer records. It preserves the configured institutions and
accounts.

Investment records are included in database backups and MySQL/SQLite engine
migrations, but are intentionally excluded from initial-data migration
package v1.
