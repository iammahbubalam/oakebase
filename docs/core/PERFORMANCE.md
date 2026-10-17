# Performance — measured, not claimed

First baseline: **2026-10-17** (core plan 34 D). Run it yourself with `make load` (about 3 minutes; it starts its own application on a random port and its own throw-away PostgreSQL 18 container, so it never touches a running backend or your database). The harness is `core/src/test/java/com/oakebase/loadtest/LoadBaseline.java`; the class name has no `IT` suffix on purpose, so `make verify` never runs it.

## What was measured

Real HTTP to the real application, real PostgreSQL 18, four paths at 1, 8 and 32 concurrent callers, 10 seconds per cell, after 120 warm-up sales. Client, application and database share **one machine (12 logical CPUs, Linux, Java 25)**, and the pool is HikariCP's default (10). Sales are spread over 20 products so the figures are throughput, not one hot stock row (the hot-row case is the concurrency tests' job). Every request returned its expected status (zero errors in every cell).

| path | callers | requests | req/s | p50 ms | p95 ms | p99 ms | max ms |
|---|---:|---:|---:|---:|---:|---:|---:|
| login (BCrypt cost 12) | 1 | 41 | 4.1 | 243 | 248 | 292 | 292 |
| login | 8 | 278 | 27.8 | 291 | 321 | 341 | 359 |
| login | 32 | 360 | 36.0 | 853 | 1509 | 1842 | 2949 |
| list 50 invoices | 1 | 1168 | 116.8 | 7.5 | 15.2 | 22.1 | 46.9 |
| list 50 invoices | 8 | 4621 | 462.1 | 16.7 | 26.4 | 34.1 | 57.2 |
| list 50 invoices | 32 | 10847 | 1084.7 | 23.8 | 61.0 | 89.8 | 206.7 |
| stock availability | 1 | 3178 | 317.8 | 3.0 | 4.2 | 5.3 | 23.1 |
| stock availability | 8 | 16897 | 1689.7 | 4.5 | 6.3 | 8.0 | 19.2 |
| stock availability | 32 | 19067 | 1906.7 | 16.0 | 25.5 | 34.9 | 84.1 |
| **quick sale** | 1 | 111 | 11.1 | 71 | 200 | 236 | 241 |
| **quick sale** | 8 | 219 | 21.9 | 188 | 773 | 5967 | 9070 |
| **quick sale** | 32 | 214 | 21.4 | 1250 | 3014 | 8649 | 9718 |

(A quick sale is the heaviest write: stock lock, fiscal-period lock, the gapless entry-number sequence, an order, a delivery, an invoice, a receipt and two journal entries, all in one transaction.)

## How to read it

- **Reads are not the concern.** A 50-row invoice list answers in 7–24 ms at p50 and about 1,000 per second at 32 callers; a stock availability read in 3–16 ms at about 1,900 per second. A single business will not approach this.
- **Login is slow on purpose.** BCrypt at cost 12 is about a quarter of a second of CPU per sign-in, so about 4 per second per core is the design (a brute-force attacker pays the same price). It matters only for a morning when many people sign in at the same minute: 36 per second at 32 callers is far more than any one business needs.
- **Writes are serialized, by design, and it shows.** Quick sales top out at about **22 per second**, and they stop scaling after a single caller (11/s → 22/s at 8 callers, 21/s at 32). That is the cost of the correctness rules (one fiscal period, one gapless entry-number sequence, the ledger posted in the same transaction): concurrent sales queue behind each other for the period and sequence rows. 22 sales per second is about 79,000 an hour, which is far above any one business's counter, so the ceiling is not a problem **in itself**.
- **The tail is the finding to watch.** With 8 callers the p99 was about 6 seconds and the slowest sale 9 seconds, while the median is 190 ms; with 32 callers the slowest was 9.7 seconds. A queue of that depth should give a latency near callers ÷ throughput (8 ÷ 22 ≈ 0.4 s), so some requests are waiting far longer than their turn: the lock queue is unfair, or something holds the period/sequence rows longer than the sale itself takes. **Not yet diagnosed** (no lock-wait profile was taken in this run; the cause above is a hypothesis).
  - Why it matters: `application-prod.yaml` sets `lock_timeout = '10s'`. A sale that waits more than 10 seconds fails with a retryable error; the slowest sale here was 9.7 seconds, so sustained load of this shape would start to produce them. Real counters send far fewer simultaneous sales than 32 callers hammering without pause, but the margin is thin.
  - Follow-up (not done here): re-run with `pg_stat_activity` / `pg_locks` sampling during the 8-caller cell to see which lock the waiters queue on, and whether the fiscal-period lock should be taken later in the transaction (or as a shorter hold) so the serial section is only the part that must be serial. A fix changes the posting order in `sales`, `inventory` and `accounting`, so it needs its own plan.

## Limits of this number

One run, one machine, the client sharing the CPUs with the application and the database, a default pool, a warm cache, 120 pre-existing invoices and one location. It is an order of magnitude and a regression tripwire for the next time someone changes the posting path — not a capacity promise. Re-run `make load` after any change to posting, locking or the connection pool, and replace the table with the new run (keep the date).
