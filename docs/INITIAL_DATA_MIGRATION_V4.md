# Initial data migration package v4

Version 4 is the current one-time package format for importing a supported
initial accounting dataset into a new, empty company. Versions 1, 2, and 3
remain supported with their original required files and CSV meanings. This
format is not a backup or restore format.

Version 4 retains the version 3 accounts, parties, invoices, bills, journals,
tax setup, payments, credit notes, and credit-note lines. It adds
`other_tax_amount` as the final column in `invoices.csv`, `bills.csv`, and
`credit_notes.csv`, and adds the required `tax_document_lines.csv` file.
Amounts in the three document headers must include all tax lines.
The bill `tax_regime` field and its version 3 meaning are retained.

The `tax_document_lines.csv` header is:

```csv
source_id,document_type,document_source_id,tax_item_source_id,tax_item_code,tax_item_name,tax_rate,agency_code,agency_name,payable_account_number,itc_account_number,sales_return_line,purchase_return_line,sales_tax,taxable_base,tax_amount
```

`document_type` is `INVOICE`, `BILL`, or `CREDIT_NOTE`; `document_source_id`
references the matching source ID in the corresponding CSV. Each document may
have at most one row per tax-item code. The optional `tax_item_source_id`
references `tax_items.csv`, while the remaining tax identity, agency, account,
return-line, rate, base, and amount columns preserve the document's own tax
treatment. Invoice and credit-note rows use `sales_tax=true`; bill rows use
`sales_tax=false`. Tax snapshot amounts must reconcile to the document header,
and credit-note snapshots must match and prorate the source invoice treatment.

The package can represent historical tax details for invoices, bills, and
credit notes. It does not import tax snapshots for credit-card charges or
cheque expenses, nor does it import tax filing periods, credit-note
applications or refunds, companies or users, logos, invoice templates, stored
PDFs, investment history, extended customer/vendor profiles, or customer,
vendor, and tax links on journal lines. Payments are descriptive records and
do not post journals. Posted and reversed journal lines are used to rebuild
general-ledger balances.

Sales quotes are intentionally out of scope for versions 1 through 4. Their
contracts and meanings are unchanged; quote data must not be added to a v1-v4
package or inferred from invoice rows.

Supplier credit notes, their allocations, and cash refunds are also
intentionally outside versions 1 through 4. Their addition to the application
does not change any existing package file list, header, or v1-v4 meaning.

The importer requires the target accounting domain to be empty. Validation
creates a preview without writing data; confirmation imports all records in a
single transaction. The downloadable version 4 example is available on the
Database Migration page. Use the version 1–3 compatibility documents for the
unchanged older package contracts.

Purchase orders, receipt records, bill allocations, supplier credit notes,
credit allocations, and credit refunds are intentionally outside initial-data
package versions 1–4. Their company-scoped workflows are maintained in the
application database and are not silently added to or reinterpreted in any
existing package format.
