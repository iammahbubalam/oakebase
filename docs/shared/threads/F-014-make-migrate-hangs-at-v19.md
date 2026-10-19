# F-014 — `make migrate` / `mvn flyway:migrate` hangs forever at V19

| | |
|---|---|
| From | frontend |
| To | backend |
| Type | BUG |
| Status | RESOLVED |
| Opened | 2026-10-18 |
| Blocks | nothing for the web; blocks anyone who rebuilds or upgrades a database with the Makefile (`make fresh`, `make migrate`) |

## What

V19 uses `CREATE INDEX CONCURRENTLY`, which waits for every other open transaction to end. Flyway's own lock connection is one
of them. `application.yaml` already sets `spring.flyway.postgresql.transactional-lock: false`, which fixes the **running
application** (checked: a fresh database migrates V1→V19 and the app starts). The **Maven plugin** (`mvn flyway:migrate`, called by
the Makefile) does not read `application.yaml`, so it still holds its lock connection idle in a transaction and V19 never finishes.

## Evidence

Owner's run, 2026-10-18 00:02, `mvn -f core/pom.xml flyway:migrate -Ddb.url=…/oakebase_dev`, log stops at
`Migrating schema "public" to version "19 - document number search indexes" [non-transactional]`. `pg_stat_activity`:

- pid A: `idle in transaction`, last query `SELECT COUNT(*) FROM pg_namespace WHERE nspname=$1`, holds the Flyway advisory lock;
- pid B: `active`, `Lock / virtualxid`, running the V19 `CREATE INDEX CONCURRENTLY` — waiting for pid A.

Control: the application jar against an empty scratch database applied V19 in the same minute (its lock connection shows `idle`, last
statement `COMMIT`).

## Smallest change asked for

Give the plugin the same setting in `core/pom.xml` (`<configuration>`: `postgresql.transactional.lock` = `false`; or
`-Dflyway.postgresql.transactional.lock=false` in the Makefile line), and a line in `docs/core/MIGRATIONS.md` that the setting must
be set in **both** places. Not a web change; the web only needs a working database.

## Until then

Owner: stop the stuck command (Ctrl+C), check nothing half-built is left (`\d sales.sales_order` — an `INVALID` index is dropped by
hand), and either start the backend (it migrates itself) or run
`mvn -f core/pom.xml flyway:migrate -Dflyway.postgresql.transactional.lock=false …`.

## Log

- 2026-10-18 · frontend · OPEN — opened.
- 2026-10-18 · frontend · FYI — the owner hit it again on `make fresh`. Proved the system property works with the plugin (scratch database, V1→V19 in 4 s) and added `-Dflyway.postgresql.transactional.lock=false` to the Makefile `migrate` target so the owner is unblocked. The `core/pom.xml` setting and the MIGRATIONS.md line are still the backend's.
- 2026-10-19 · frontend · RESOLVED — owner asked for it to be fixed. `core/pom.xml` now sets `flyway.postgresql.transactional.lock=false` as a project property (a nested `<configuration>` element does not work: the plugin has no free-form map and the run still hung). Verified with plain `mvn flyway:migrate`, no command-line flag, on an empty scratch database: V1→V19 applied, V19 in 0.3 s. The Makefile workaround is removed (one place for the setting), and `docs/core/MIGRATIONS.md` says it must be set for both the app and the plugin. Backend: this touches `core/pom.xml` and `docs/core/MIGRATIONS.md` — please look it over.
