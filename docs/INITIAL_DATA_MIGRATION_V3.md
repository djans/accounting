# Initial Data Migration Package v3

Version 3 is a compatibility one-time package format for a new, empty
accounting dataset. It preserves the v2 package contract and adds customer
credit notes and their descriptive lines. It is not a backup or restore
format. Use [version 4](INITIAL_DATA_MIGRATION_V4.md) for new packages.
Versions 1 and 2 remain supported unchanged; see the
[v2 compatibility contract](INITIAL_DATA_MIGRATION_V2.md) and
[v1 compatibility contract](INITIAL_DATA_MIGRATION_V1.md).

Only a SuperAdmin can use `/database/migration`. Validation writes no data and
produces an import preview. Import requires explicit confirmation, is bound to
the selected company, and runs as one transaction. The target accounting
domain must be empty. Disable reference-data seeding before importing
(`APP_SEED_REFERENCE_DATA_ENABLED=false` or
`app.seed.reference-data.enabled=false`).

## What v3 adds

Version 3 adds `credit_notes.csv` and `credit_note_lines.csv`. Every credit
note references an invoice in `invoices.csv` and has one or more descriptive
lines. Its tax amounts are validated in proportion to the source invoice's
GST/HST/QST amounts, and issued credit notes cannot exceed the source invoice
total. Credit notes are inserted directly: the importer does not post journal
entries. Include the source journal history exactly once.

Credit-note applications and cash refunds are not part of this package format.
Do not invent an application or refund to make an opening balance reconcile.
Preserve the source credit note, its original invoice reference, and its
descriptive lines; reconcile any remaining customer credit against the
source's A/R detail and journal before importing.

## ZIP package

Download `initial-data-migration-v3-example.zip` from the SuperAdmin migration
page and validate it before import. The example uses fictional data and should
only be imported into an empty test dataset.

The UTF-8 ZIP must not exceed 20 MiB and must contain exactly these 19 files,
with no directories, duplicates, or extra entries. All files are required,
including CSVs with only a header.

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
credit_notes.csv
credit_note_lines.csv
```

`manifest.json` must contain exactly:

```json
{
  "format": "cogitosum-accounting-migration",
  "version": 3
}
```

## Credit-note headers

```text
# credit_notes.csv
source_id,credit_note_number,invoice_source_id,credit_note_date,status,reason,subtotal,gst_amount,hst_amount,qst_amount,total_amount

# credit_note_lines.csv
source_id,credit_note_source_id,line_number,description,quantity,unit_price,total
```

Source IDs are unique within each file and use only letters, digits, `.`, `_`,
`:`, and `-`. `invoice_source_id` references `invoices.csv`;
`credit_note_source_id` references `credit_notes.csv`. Credit note line numbers
must be positive and unique within each credit note. Each note must contain
one or more lines, and their totals must equal the note subtotal. Line totals
must equal quantity multiplied by unit price, rounded to two decimal places.
The note total must equal subtotal plus GST, HST, and QST. Monetary values are
non-negative and have at most two decimal places. Dates use `YYYY-MM-DD`.

The imported invoice status may be `CREDITED` only when issued credit notes
exist and the paid amount plus issued credit total covers the invoice total.
For invoices with an issued credit note, the sum of those notes cannot exceed
the invoice total. Check source payment and journal data separately; payment
and credit-note rows do not create journals.

For account hierarchy, tax configuration, payment records, common validation
rules, and the remaining CSV headers, see the
[v2 package contract](INITIAL_DATA_MIGRATION_V2.md). Changes to the import
contract must retain v1 through v3 behavior and keep the sample ZIPs, tests, and
English/French in-app documentation synchronized.
