# Copilot project rules

## Java and Spring versions

- Generate and update code for Java 25, Spring Boot 4.1.1, and Spring Framework 7.0.9.
- Prefer APIs and configuration compatible with these versions; do not introduce older-version patterns or deprecated APIs when a current alternative is available.

## Localization

- Preserve both `src/main/resources/messages_fr.properties` and `src/main/resources/messages_en.properties`.
- Preserve every `src/main/resources/i18n/*_fr.properties` and `*_en.properties` bundle.
- Never rename message keys with a locale suffix such as `_fr`, `_fr_CA`, `_en`, or `_en_CA`.
- Locale-specific files contain translations only; templates and Java code must always reference the stable key (for example `#{stat.customers}`).
- When adding a translatable label, add the same stable key to both the French and English bundles.
- Do not delete or replace existing translation entries while changing unrelated features.
- When a translation key is no longer referenced by Java code or templates, remove it from both language bundles; do not retain unused translation properties.
- Keep locale fallback behavior language-based: regional locales such as `fr_CA` must resolve to `fr`, and `en_CA` to `en`.

Before completing a change, verify that both language bundles still contain the keys used by modified templates.

## Number and date display

- Display numeric values in tables with exactly two decimal places; do not show additional fractional digits.
- Display dates without hours, minutes, seconds, or milliseconds. Date-only values must never include a time component.

## Canadian accounting and tax

- Treat Canadian accounting and tax rules as the default for accounting features; preserve double-entry bookkeeping and distinguish draft documents from issued and posted documents.
- Credit notes may contain multiple descriptive lines. Keep each line auditable against the original invoice, calculate credit and tax totals from the original invoice's applicable GST/HST/QST treatment, and never exceed the remaining creditable amount.
- Do not double-count customer credits when applying them to invoices or issuing cash refunds. Keep the source credit note, application or refund, and related dates traceable.
- When a rule depends on province, tax regime, or current CRA/Revenu Québec guidance, state the assumption and avoid presenting uncertain legal or tax conclusions as authoritative.

## Markdown documentation

- Keep repository Markdown files (`*.md` and `*.MD`) accurate when a change affects application behavior, setup, APIs, architecture, database schemas, or developer workflows.
- Review and update the relevant documentation in the same change; also update links and references when files move or are removed.
- Remove Markdown documents that are obsolete or redundant instead of leaving stale instructions or implementation snapshots in the repository. Preserve historical material only when it is explicitly labeled as historical and remains useful.
- Prefer one current reference per topic. Do not describe old implementation details, unsupported database engines, completed roadmap items, or endpoint lists as current.

## Action buttons

- Whenever a page is added or modified, make every action button and button-styled link on that page icon-only; do not leave visible button text.
- Choose an icon and semantic color appropriate to the action (for example, green for issue/save, blue for edit/download, and red for delete/cancel).
- Give every icon action a localized `title` tooltip and a matching `aria-label`; add the stable key to both English and French bundles.
- Initialize Bootstrap tooltips on pages that use `data-bs-toggle="tooltip"`.
- In table action columns, place each row’s actions side by side in a horizontal flex container rather than stacking them vertically.

## Database schema files and migrations

- Keep `src/main/resources/schema.sql` (MySQL) and `src/main/resources/schema-sqlite.sql` (SQLite) synchronized with every persistent schema change and the JPA entities. These files initialize fresh database instances and are used when resetting a database.
- In this multi-company application, adding a company to an existing database adds company data; it does not require rerunning either schema file. Use the schema files when that company has a separate, newly initialized database.
- For existing installations, also add and register a forward-only, database-compatible schema migration. The fresh-install schema files do not replace migrations.
- For every change affecting persistence, backup/restore, or database-engine migration, explicitly assess its impact on the MySQL ↔ SQLite migration path attempted here. Preserve data in both directions and test both MySQL → SQLite and SQLite → MySQL when affected, including SQLite `DATE` imports/exports and date-range predicates; success in one direction does not establish the reverse path.
- When removing or renaming an application-owned table or column, explicitly handle the obsolete object in the forward migration: preserve or transform required data first, then drop the old table or column using SQL or equivalent dialect-specific migration code. Also remove it from both fresh-install schema files; absence from a `CREATE` script does not remove it from an existing database.
- Set `requiresBackup` for removals that discard or reinterpret data, and test that obsolete tables and columns are removed on both MySQL and SQLite. Do not drop unfamiliar or custom database objects merely because they are absent from the current schema.
- Update schema and migration tests and the relevant schema-version documentation in the same change.

## Initial-data migration packages

- When changing `schema.sql`, an entity, or persistence rules for data handled by `InitialDataMigrationService`, review the package contract and its validation/import path in the same change.
- Keep the package file list, CSV headers, parsing and relationship validation, entity mapping, and migration tests consistent with the supported schema.
- If a change affects the package format incompatibly, introduce a new format version and preserve support for existing versions; do not silently change the meaning of version 1.
- Update migration-package documentation and both English and French translations when their behavior or instructions change.
