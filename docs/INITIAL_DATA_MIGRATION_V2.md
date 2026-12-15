# Initial Data Migration Package v2 (compatibility)

Version 2 is a compatibility package format for a new, empty accounting dataset.
Use [version 4](INITIAL_DATA_MIGRATION_V4.md) for new packages; it preserves
configured-tax snapshots. Version 2 remains supported without
changing its headers or meaning. It is not a database backup or restore
format. Version 1 also remains supported; see
[the v1 contract](INITIAL_DATA_MIGRATION_V1.md).

Only a SuperAdmin can use `/database/migration`. The package is validated
without writing data, then imported only after explicit confirmation. Both
preview and confirmation are bound to the company selected in the authenticated
session. The target must have no migration-domain records, including tax
agencies, items, groups, or codes. Existing data is never merged, updated, or
deleted. The confirmed import is one serializable transaction.

Disable reference-data seeding before importing
(`APP_SEED_REFERENCE_DATA_ENABLED=false` or
`app.seed.reference-data.enabled=false`). Bootstrap company and user records
are allowed; seeded accounting or tax reference data is not.

## What v2 includes

Version 2 imports:

- chart-of-account categories and parent-account relationships;
- customers, vendors, invoices and bills, including `bills.tax_regime`;
- tax agencies, tax items, tax groups, group-item memberships, and tax codes;
- customer payments and vendor bill payments;
- balanced journal history and reconstructed general-ledger balances.

It does not import credit notes, allocations, or refunds; use v3 for credit
notes. It also excludes investment
institutions or investment history, company/user settings, logos, invoice
templates or stored PDFs, extended customer/vendor profiles, or customer,
vendor, and tax references on journal lines. Bank statement account identifiers
are excluded and must be configured manually after import. Do not mark an invoice as
`CREDITED` without its credit-note records; that status is rejected.

## Accounting and payment behavior

Journal entries are the authoritative accounting history. Only `POSTED` and
`REVERSED` journal lines contribute to reconstructed general-ledger balances.
Importing an invoice, bill, or payment does not create posting journals.
Include the source journal postings exactly once; this avoids both omitted
activity and double-counting.

For invoices and bills, `opening_paid_amount` is the amount already paid before
the payment rows included in this package. The paid amount after import is that
opening amount plus payments with status `PENDING` or `COMPLETED`. The importer
validates that the result does not exceed the document total and is consistent
with `PAID` or `PARTIALLY_PAID` status. `FAILED`, `REFUNDED`, and `CANCELLED`
payment rows remain available as history but do not reduce the outstanding
balance.

The payment records are linked to their source invoice or bill and retain the
date, method, status, transaction ID, notes, and optional bank/receivable
accounts. They are inserted directly; payment posting services are not called.
For example, a payment after a June 30 cut-off belongs in the payment file and
its balanced journal entry, not in the opening paid amount.

## ZIP package

Download and validate `initial-data-migration-v2-example.zip` from the
SuperAdmin migration page. The example uses fictional data and should only be
imported into an empty test dataset.

The UTF-8 ZIP must not exceed 20 MiB and must contain exactly these 17 files,
with no directories, duplicates, or extra entries. All CSVs are required,
including those with only a header.

```text
manifest.json
accounts.csv
customers.csv
vendors.csv
invoices.csv
invoice_lines.csv
bills.csv
bill_lines.csv
journal_entries.csv
journal_lines.csv
tax_agencies.csv
tax_items.csv
tax_groups.csv
tax_group_items.csv
tax_codes.csv
payments.csv
bill_payments.csv
```

`manifest.json` must contain exactly:

```json
{
  "format": "cogitosum-accounting-migration",
  "version": 2
}
```

CSV uses UTF-8, a comma delimiter, canonical header names in the exact order
below, and RFC-style quoted values with doubled-quote escaping. Text values
must not begin with `=`, `+`, `-`, or `@`. Source IDs are unique in their file
and may contain only letters, digits, `.`, `_`, `:`, and `-`. They are package
references, not application database IDs.

## Version 2 headers

The following existing v1 files retain their exact v1 headers:
`customers.csv`, `vendors.csv`, `invoice_lines.csv`, `bill_lines.csv`,
`journal_entries.csv`, and `journal_lines.csv`. The changed and added files
have these canonical headers:

```text
# accounts.csv
source_id,account_number,account_name,account_type,description,is_active,category,parent_account_source_id

# invoices.csv
source_id,invoice_number,customer_source_id,invoice_date,due_date,status,subtotal,gst_amount,hst_amount,qst_amount,total_amount,opening_paid_amount,tax_regime,notes

# bills.csv
source_id,bill_number,vendor_source_id,bill_date,due_date,status,subtotal,gst_amount,hst_amount,qst_amount,total_amount,opening_paid_amount,tax_regime,notes

# tax_agencies.csv
source_id,code,name,address,website,account_number,is_active

# tax_items.csv
source_id,code,name,rate,for_sales,for_purchases,sales_return_line,purchase_return_line,agency_source_id,payable_account_source_id,itc_account_source_id,is_active

# tax_groups.csv
source_id,code,name,is_active

# tax_group_items.csv
source_id,tax_group_source_id,tax_item_source_id

# tax_codes.csv
source_id,code,name,sales_group_source_id,purchase_group_source_id,is_active

# payments.csv
source_id,invoice_source_id,bank_account_source_id,ar_account_source_id,amount,payment_date,payment_method,status,transaction_id,notes

# bill_payments.csv
source_id,bill_source_id,bank_account_source_id,amount,payment_date,payment_method,status,transaction_id,notes
```

The other v1 headers are documented in
[the v1 contract](INITIAL_DATA_MIGRATION_V1.md#canonical-headers).

## Field rules and references

- Dates use ISO `YYYY-MM-DD`; `posted_date` may be a local ISO date-time.
- Monetary amounts are non-negative with at most two decimal places. Payment
  amounts must be greater than zero.
- Tax `rate` is a non-negative decimal with at most five places, stored as a
  fraction: for example, `0.05000` represents 5%. Configure rates to match the
  applicable tax treatment; this format does not determine legal tax rules.
- Booleans are lowercase `true` or `false`.
- `account_type` accepts `ASSET`, `LIABILITY`, `EQUITY`, `REVENUE`, `EXPENSE`,
  `CONTRA_ASSET`, and `CONTRA_LIABILITY`. `category` is optional and, when
  provided, accepts an `AccountCategory` enum value. Parent references must
  point to an account in the package; self-parenting and cyclic hierarchies are
  rejected.
- `agency_source_id` points to `tax_agencies.csv`. Optional payable/ITC account
  references in `tax_items.csv` point to `accounts.csv`.
- `tax_group_source_id` and `tax_item_source_id` point to `tax_groups.csv` and
  `tax_items.csv`. A group cannot contain the same item twice.
- Optional sales/purchase group references in `tax_codes.csv` point to
  `tax_groups.csv`; at least one group is required for each tax code.
- `invoice_source_id` and `bill_source_id` point to their corresponding
  document files. Optional bank/receivable account references point to
  `accounts.csv`.
- Invoice and bill line numbers must be positive and unique within each
  document. Each document requires at least one line; line totals must equal
  quantity multiplied by unit price, rounded to two places. Subtotals and
  document totals must match the imported lines and tax columns.
- Payment statuses use `PENDING`, `COMPLETED`, `FAILED`, `REFUNDED`, or
  `CANCELLED`; methods use the `PaymentMethod` enum values.
- Every journal requires at least two lines, unique line numbers, exactly one
  non-zero debit or credit per line, and balanced debits and credits.

When persistent entities, schema columns, relationships, or persistence rules
change, review both migration contracts, validation and mapping, both sample
packages, migration tests, and English/French in-app documentation. Version 1
must remain compatible; incompatible package changes require a new version.
