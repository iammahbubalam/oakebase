# Migrations after launch

**Rule.** Launched 2026-10-17 (owner's instruction, core plan 33). `V1`–`V18` are the baseline and are **frozen**: `MigrationFreezeTest` keeps their SHA-256 in `core/src/test/resources/migration-baseline.sha256` and fails the build if one is edited, renamed or removed. A schema change is a **new** file with the next number (`V19__…sql`). Do not regenerate the baseline to make the test pass — that is the edit it exists to stop. Flyway refuses an out-of-order version, so a new file is always numbered above everything already applied.

## Checklist for every new migration

1. **Additive first.** Add a nullable column, or a `NOT NULL` column **with a default**; add a table; add an index. Dropping or renaming a column the running version still reads is a *two-release* change: release 1 stops using it, release 2 drops it.
2. **Indexes on a populated table: `CREATE INDEX CONCURRENTLY IF NOT EXISTS`**, in a file that holds nothing else. Flyway sees the statement and runs the file outside a transaction by itself (no header needed; `V19` is the example). A plain `CREATE INDEX` blocks writes. A failed concurrent build leaves an INVALID index: drop it, run again. **Flyway's lock must not be a transaction**: `spring.flyway.postgresql.transactional-lock: false` in `application.yaml` for the app, and the `flyway.postgresql.transactional.lock` property in `core/pom.xml` for `make migrate` / `mvn flyway:migrate` (the plugin does not read `application.yaml`). With the default, Flyway's own lock connection stays idle in a transaction and the concurrent build waits for it forever.
3. **`SET lock_timeout`** at the top of any `ALTER TABLE` on a hot table (`SET LOCAL lock_timeout = '5s'`), so a blocked migration fails fast instead of queueing every request behind it.
4. **`NOT NULL` / `CHECK` / foreign key on an existing table:** add as `NOT VALID`, then `VALIDATE CONSTRAINT` in a later statement — validation does not hold the heavy lock.
5. **One concern per file.** A file that adds a column *and* backfills *and* adds an index cannot be partly retried.
6. **Ledgers stay append-only** (`journal_entry`, `journal_line`, `stock_movement`, `audit_log`, `payment_allocation`): a new ledger table gets `platform.forbid_mutation()` in the same file; never rewrite a ledger row to "fix" history — post a reversing entry.
7. **Enum-like columns:** a new value means changing the `CHECK` list *and* the Java enum together; the lockstep test fails otherwise. Widening a `CHECK` is a drop + add (use `NOT VALID` if the table is large).
8. **Cross-module references stay plain `uuid`, no foreign key.** Within a module, foreign keys are fine and every foreign key is indexed.
9. **Keys are `uuidv7()`**, money `NUMERIC(19,4)`, quantity `NUMERIC(19,6)`, timestamps `timestamptz`.
10. **Seed data** that startup already syncs (permissions, system roles) is not migrated.

## Testing a migration against real data

The test suite starts from an empty database, which is what a fresh install meets. A deployed database is not empty. Before releasing a migration that touches an existing table, restore a copy of production (or the `make demo` data) into a scratch database and run it there; check it finishes in seconds, then run the application's full suite against it. Keep the scratch database away from anything the owner uses.

## Rolling back

Flyway does not undo. A bad migration is fixed by a **new** migration; the previous release must keep working with the schema as the new one leaves it (hence "additive first"). Take a backup before every release that carries a migration.
