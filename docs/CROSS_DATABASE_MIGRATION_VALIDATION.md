# Cross-database migration validation

The database engine migration must preserve application data in both
directions: MySQL to SQLite and SQLite to MySQL. A passing test in one
direction does not establish that the reverse direction works.

## Current validation

The focused validation run completed 59 tests successfully across:

- `DatabaseBackupServiceTargetImportTest`
- `EncryptedMigrationPreviewStoreTest`
- `DatabaseMigrationTargetSchemaTest`
- `DatabaseMigrationServiceTest`
- `DatabaseSchemaVersionServiceTest`
- `DatabaseEngineMigrationWebControllerTest`
- `InitialDataMigrationServiceTest`

The tests cover SQLite schema migration, reset behavior (including deletion
of a custom table), shared preview encryption and concurrent one-time use,
backup inventory/hash checks, document checksums, and SQLite/H2
MySQL-compatible fixture paths in both directions. They do not connect to a
real MySQL server. Docker is installed but its daemon is unavailable in this
environment, and no local MySQL service is running.

## Not yet validated

- SQLite to MySQL using a real MySQL server.
- MySQL to SQLite using a real MySQL source database.
- Preservation of SQLite `DATE` values and date-range query behavior in both
  directions against both actual database engines.
- End-to-end preservation of tax document snapshots, account mappings,
  journal balances, and other application data in both directions.

Do not treat these migrations as fully verified until the checks above have
been run against disposable databases for both engines. Never use a production
database for migration tests.
