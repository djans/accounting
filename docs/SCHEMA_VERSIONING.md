# Database schema versions

The installed schema version starts at `1.0.0`. The current application version is declared by the highest entry in `DatabaseSchemaVersionService.MIGRATIONS`; version `1.1.0` introduces the schema-version ledger, `1.2.0` adds the invoice `tax_regime` column, `1.3.0` moves authorization roles to company memberships and adds unique user ShortIDs, `1.4.0` adds OFX/QFX import identity and company-scoped bank categorization, `1.5.0` adds company logo storage and cancellation audit fields for invoices and bills, `1.6.0` adds company-scoped invoice template storage, `1.7.0` adds storage for final invoice PDF snapshots, `1.8.0` adds credit-note headers and line items, `1.9.0` adds customer-credit refunds, `1.10.0` adds customer-credit allocations to other invoices, `1.11.0` adds mapped customer profile fields, `1.12.0` aligns payment and vendor columns and normalizes legacy SQLite date values, `1.13.0` stores SQLite date text in a format readable by JDBC and Hibernate, `1.14.0` aligns SQLite date storage with JDBC date-range parameters, `1.15.0` adds investment institutions, dated valuation snapshots, positions, and transfer history, `1.16.0` establishes Quebec as the default province for new companies without rewriting existing company settings, `1.17.0` adds per-tax document snapshots and other-tax totals, `1.18.0` adds company-scoped sales quotes, lines, and tax snapshots, `1.19.0` adds supplier credit notes, source-linked descriptive lines, tax snapshots, allocations, refunds, and bill credited balances, `1.20.0` adds supplier-document references and card-liability settlements, `1.21.0` adds company-scoped purchase orders, tax snapshots, partial receipts, and bill allocations, `1.22.0` adds a unique optional link from imported bank transactions to matching journal entries, `1.23.0` adds snapshots of journal-line tax configuration, `1.24.0` adds auditable tax-filing payment and refund settlements, `1.25.0` adds controlled bank-reconciliation reopening and OFX/QFX account identity, `1.26.0` adds durable fiscal-year close/reopen audit history and backfills existing closed fiscal years, and `1.27.0` adds document checksums and durable document activity.

Version `1.28.0` adds the temporary `migration_import_previews` table for
encrypted initial-data import previews shared across application instances.
Preview packages use AES-256-GCM and are deleted after expiration or successful
consumption. All instances must use the same Base64-encoded 32-byte
`APP_MIGRATION_PACKAGE_ENCRYPTION_KEY`; preview is unavailable without it.
This temporary table is excluded from backup exports and cross-engine
migrations, and a full database restore clears any existing previews.

## Keeping database schemas in sync

Whenever a change affects the stored structure (entities, columns, relationships, constraints, or indexes), update both engine schemas:

- `src/main/resources/schema.sql` is the MySQL schema.
- `src/main/resources/schema-sqlite.sql` is the SQLite schema.

Keep their effective table and column structures aligned with each other and with the JPA entities. The files use different SQL dialects; do not copy MySQL DDL into the SQLite file. A schema change is incomplete until both files and the relevant schema/migration tests have been updated.

These schema files initialize new databases and are used by the destructive schema reset. They do not upgrade populated installations. For those, also provide and register a forward-only migration as described below. Keep the migration idempotent where possible, account for each supported SQL dialect, and update any database-specific repository or migration implementation affected by the change. When adding another database engine, add its own schema and validation path before declaring it supported.

## Keeping initial-data migration documentation in sync

Whenever a database or entity change affects data handled by
`InitialDataMigrationService`, review its package headers, parsing and
validation rules, relationship checks, entity mapping, and migration tests.
Keep `docs/INITIAL_DATA_MIGRATION_V1.md` through
`docs/INITIAL_DATA_MIGRATION_V4.md`, plus the documentation shown at
`/database/migration/documentation`, accurate in English and French.
Review and update the downloadable examples for each supported version,
including the v1 and v2 resource directories and the composed v3 and v4 ZIPs.
Validate each ZIP with the importer in a test. Document fields intentionally
excluded from the import.
Never silently change the meaning or required headers of an existing package
version; use a new version for incompatible changes and retain support for
previously released versions.

## Releasing a schema change

1. Update both engine schema files so fresh databases and a full schema reset get the latest structure.
2. Create a forward-only SQL migration in `src/main/resources/db/migration/`, named `V<major>_<minor>_<patch>__<description>.sql`, for already-populated databases.
3. Register its `SchemaMigration` in `DatabaseSchemaVersionService.MIGRATIONS` with a version greater than the preceding entry. Increment the minor or patch component for compatible changes; increment the major component for a breaking schema change.
4. Set `requiresBackup` when the migration can discard, truncate, or reinterpret existing data. The update page will require the SuperAdmin applying the global migration to confirm that a backup was downloaded.
5. Keep each migration safe to retry if possible. The runner applies every registered migration after the installed version, in semantic-version order, and records each completed version. It stops at the first failure and does not mark that migration complete.
6. Do not use the schema files or legacy startup migration runners as a substitute for versioned migrations on existing databases. New releases must wait for the administrator's approval on the schema-version page.
7. When removing or renaming an application-owned table or column, explicitly migrate or preserve any required data, then drop the obsolete object in the forward migration using SQL or equivalent dialect-specific code. Remove it from both fresh-install schemas and test that the old object is absent after migration on MySQL and SQLite. Set `requiresBackup` if the change discards or reinterprets data. Do not drop unknown or custom objects merely because they are absent from the current application schema.

After sign-in, accounts still using the initial credentials are first offered the credential-update page. Choosing to continue without changing them remembers that choice in the current browser, so the prompt is not shown again there. A stale or unsupported schema is shown at `/database/schema`. Company administrators can review known versions; only SuperAdmins can download the whole-database backup or apply the full pending migration sequence. Unknown database versions and missing migration scripts are blocked rather than guessed.

Version `1.3.0` copies each existing account's legacy role to its company
memberships (`VIEWER` becomes `AUDITOR`) and adds the account ShortID column.
The migration resumes safely if only some of its columns or index were added
before an earlier attempt failed. The application assigns existing ShortIDs
after the schema update. The legacy
`app_users.role` column may remain in upgraded databases, but authorization
uses only `user_company_memberships.role`.

Version `1.4.0` adds bank FITID and suggested-category/review columns plus the
company-scoped `bank_categorization_rules` table. It uses retry-safe,
database-specific DDL for both MySQL and SQLite. Bank statement transactions
are not part of the initial-data migration package.

Version `1.5.0` adds nullable company logo data and content type, plus
cancellation reason and timestamp fields for invoices and supplier bills. It
uses retry-safe, database-specific DDL for MySQL and SQLite.
The nullable columns are also ensured by a pre-authentication compatibility
step so Hibernate can load users and companies on installations that have not
yet opened the schema-version page. This does not advance the version ledger;
the SuperAdmin still applies the pending versioned migration there.

Version `1.6.0` adds company-owned DOCX invoice templates and a company index.
Template data is stored as a database binary large object and is not included
in the initial-data migration package.

Version `1.7.0` adds the `invoice_final_pdfs` table for immutable PDF snapshots
of invoices issued as final. The snapshots are part of database backups, but
are intentionally excluded from the initial-data migration package.

Version `1.8.0` adds company-scoped credit notes and their line items. Issued
credit notes retain a link to the source invoice and are included in database
backups, but are intentionally excluded from initial-data migration package v1.

Version `1.9.0` adds auditable cash refunds for customer credit created by
issued credit notes. Version `1.10.0` adds auditable allocations of that
available credit to another invoice for the same customer, including reversal
date and reason. Credit-note refunds, allocations, and their related records
are included in database backups, but remain intentionally excluded from
initial-data migration package v1.

Version `1.11.0` adds the customer contact, billing, cheque, and tax columns
already mapped by the `Customer` entity but absent from earlier schemas. The
new descriptive fields are nullable, while the new tax-tracking and inactive
flags default to false, preserving existing customer records. The same
retry-safe migration implementation supports MySQL and SQLite.

Version `1.12.0` adds the payment receivables-account reference and mapped
vendor profile fields missing from earlier schemas. It also converts legacy
SQLite `DATE` values serialized as ISO timestamps while preserving their
calendar dates, and makes backup import recognize SQLite's generic JDBC
metadata for columns declared as `DATE`.

Version `1.13.0` normalizes affected SQLite date-only or ISO timestamp text to
`YYYY-MM-DD 00:00:00.000`, which the SQLite JDBC driver and Hibernate can read
consistently.

Version `1.14.0` converts those text values to the JDBC `DATE` representation
used by SQLite's driver, so date-range predicates compare matching SQLite
storage classes. Backup import binds date values as JDBC `DATE` values and
continues to accept epoch-millisecond dates from SQLite exports. The migration
requires a pre-migration backup.

Version `1.15.0` adds company-owned investment accounts, valuation snapshots,
position details, and investment transfer records. It is additive and
non-destructive, and uses database-specific identity and date-time types for
MySQL and SQLite. Snapshot and transfer dates are included in SQLite date
compatibility and backup/migration coverage. Investment records are not part
of initial-data migration packages v1 through v4.

Version `1.16.0` makes Quebec the default tax province for newly created
companies. Existing company province values are preserved. Some databases may
already have applied an earlier, uncommitted version of this migration that
changed Ontario (`ON`) values to Quebec (`QC`). Those rows are now ambiguous:
the application cannot distinguish a legitimate Quebec choice from an Ontario
value rewritten by that earlier migration. Review those companies manually
against source records. Do not run a mass `QC`-to-`ON` conversion.

Version `1.17.0` stores each configured tax item, rate, agency, return-line
mapping, ledger account, taxable base, and amount with its source document.
Issued-document snapshots remain unchanged when company tax settings are
edited. It also adds aggregate other-tax amounts to invoices, bills, and
credit notes. MySQL and SQLite use the same relationships and cascading
document cleanup. Initial-data migration package compatibility must be
maintained separately from this database migration. Package v4 carries these
snapshots for invoices, bills, and credit notes and retains support for v1-v3.

Version `1.18.0` adds company-scoped sales quotes, descriptive lines, and
immutable configured-tax snapshots. An accepted quote itself constitutes the
sales order; no separate order document is created. Quotes are non-posting and
do not affect receivables or tax filings. Converting an accepted quote creates
one draft invoice, preserving its customer, dates/terms, notes, line items, and
tax treatment; accounting starts only when that invoice is issued. Quotes are
intentionally excluded from initial-data migration package versions 1 through
4; those package contracts are unchanged.

Version `1.19.0` adds separate AP supplier-credit records. A credit must cite
one or more bill lines from its source bill; the issued note records a balanced
AP/expense/tax journal using the bill's saved tax metadata. Credit tax amounts
are prorated from the source bill's tax snapshots using the credit subtotal
relative to the source subtotal. Allocations only reattribute the already-posted
AP credit between bills and do not create a second journal; cash refunds debit
the selected bank account and credit AP. A credit cannot exceed the source
bill's uncredited total, and allocation plus refund use cannot exceed the note.
Supplier credits, allocations, and refunds are intentionally outside initial
data package versions 1 through 4; those package contracts remain unchanged.

Version `1.20.0` adds optional supplier-document references to bills, card
charges, and cheques so exact vendor references can be cross-checked without
blocking based only on amount or date. Card-statement settlements are separate
bank-to-card-liability journals and never post another expense. Settlements are
company-scoped, unique by card account and statement reference, and cannot
exceed the posted outstanding card liability.

Version `1.21.0` adds company-scoped purchase orders, order lines and saved tax
snapshots, partial receipt records, and partial bill-allocation records. These
are operational records, not posting events; accounting remains in the
supplier bill lifecycle.

Version `1.22.0` adds a nullable unique journal-entry link to imported bank
transactions. It preserves existing imports and supports matching a statement
line to one posted bank-account journal entry before the line is included in a
reconciliation.

Version `1.23.0` adds nullable tax rate, eligibility, agency, ledger-account
and return-line snapshots to journal entries. New journals preserve the tax
configuration used when they are created, and reversals copy those snapshots.
Existing journal rows are left unchanged because their historical
configuration cannot be reconstructed reliably.

Version `1.24.0` adds company-scoped `tax_filing_settlements` to preserve each
partial payment or refund with its date, bank account (nullable only for
legacy backfill), journal, and recorded actor. Existing positive `PAID`
periods with a payment journal receive one historical settlement; zero-balance
periods become `SETTLED`, while negative balances or unsupported paid records
return to `FILED` so they are not represented as received refunds. The
migration requires a backup because it corrects legacy statuses and creates
settlement history that cannot be reconstructed for every old record.

Version `1.25.0` adds the optional hashed OFX/QFX account identifier to
`chart_of_accounts`, adds reopening status and audit fields to reconciliation
sessions, and stores statement/source snapshots on reconciliation report lines.
Existing reports and their data are preserved. The report-line unique key
changes from journal-entry-only to `(session_id, journal_entry_id)` so a
reopened entry can be reported in a later reconciliation without changing the
prior report. Existing sessions are marked `COMPLETED` but are not reopenable:
the migration cannot reconstruct the payment/check statuses that reopening
must restore. The SQLite migration rebuilds the report-line table while
preserving all columns and recreating its existing indexes and triggers. No
existing accounting values are discarded or reinterpreted, so this migration
does not require a backup.

Version `1.26.0` adds company-scoped close/reopen events for fiscal years and
backfills the last available close metadata from existing closed years.
Historical reopen events that were not previously retained cannot be
reconstructed. No existing accounting amounts are changed or discarded, so
this migration does not require a backup.

Version `1.27.0` adds SHA-256 checksums for invoice/bill attachments and final
invoice PDFs, backfills hashes for existing stored files, and creates a
company-scoped document audit trail. The migration is additive and does not
discard document data. Historical actors and actions cannot be reconstructed;
new uploads, downloads, deletions, final-PDF creation/download/export, and
database restores are recorded going forward. Final invoice PDF snapshots are
insert-only, and attachments can only be deleted while their parent is a
draft. JSON backups and MySQL/SQLite database migrations carry the checksums
and verify stored bytes; older imports with missing checksum fields are
backfilled from the imported content. Document files and audit events remain
outside initial-data migration packages v1 through v4.

The **Restart from scratch** action on the Administration Reset page is a destructive SuperAdmin operation. It offers a backup download, drops the database tables, reinstalls the schema for the active database engine, and applies every registered migration. The reset removes user accounts. The `local` profile defaults the first administrator to `root@example.com` / `password`; `development`, `staging`, and `production` require `APP_BOOTSTRAP_ADMIN_EMAIL` and `APP_BOOTSTRAP_ADMIN_PASSWORD` when bootstrapping an empty database after reset. Configure `APP_SUPER_ADMIN_EMAILS` after reset to restore global SuperAdmin access. after restarting the application and signing in again, a SuperAdmin can optionally use the initial-data import linked from Reset; see [the current package contract](INITIAL_DATA_MIGRATION_V4.md) and [the v1 compatibility contract](INITIAL_DATA_MIGRATION_V1.md).
