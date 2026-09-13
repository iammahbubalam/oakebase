# Oakebase Architectural Critique & Solutions

This document outlines three key architectural challenges identified in the Oakebase system and proposes engineering solutions to address them as the system scales.

## 1. Polling Postgres for Events (The Outbox Pattern)

### The Problem
While the Transactional Outbox pattern is great for ensuring events are reliably published without two-phase commits, using a poller against a Postgres table (`SELECT * FROM outbox WHERE processed = false`) is problematic at scale. As the ERP scales, having workers constantly query the database will hammer the primary transactional database with read/write I/O, eventually degrading the performance of standard user requests and creating lock contention.

### Engineering Solutions
*   **Short-Term Fix (Lean & Cheap): Use `LISTEN / NOTIFY` + `SKIP LOCKED`.**
    Instead of actively polling, utilize Postgres' built-in pub/sub system. When a transaction inserts a row into the outbox table, it issues a `NOTIFY new_event`. The application maintains a persistent connection that `LISTEN`s for this notification. The app goes to sleep until it is notified, at which point it runs the `SELECT ... FOR UPDATE SKIP LOCKED` query. This drops database polling load to absolute zero while keeping infrastructure simple (no Kafka needed yet).
*   **Long-Term Fix (Enterprise Scale): Change Data Capture (CDC) with Debezium.**
    Once the company scales to hundreds of transactions a second, keep the outbox table (vital for transactional integrity) but stop the Java app from reading it entirely. Instead, attach **Debezium**. Debezium reads the Postgres WAL (Write-Ahead Log) at the disk level and streams outbox inserts directly into a message broker (Kafka). This completely removes the read load from Postgres.

## 2. Cross-Module Foreign Keys Without DB Constraints

### The Problem
The current documentation notes: *"Cross-module foreign keys are just plain UUIDs without database-level constraints."*
While this achieves logical decoupling (e.g., the `sales` module doesn't strictly depend on the `customer` schema), it is a massive risk for data anomalies. If someone manually deletes a customer, or if there is a bug in the code, the `sales` module now holds a `customer_id` that points to a ghost. Application-level checks are not a substitute for database referential integrity.

### Engineering Solutions
*   **Decision A (The Pragmatic Approach): Use Database Constraints.**
    Just because the Java code is strictly decoupled via `ArchUnit` does not mean the monolithic database has to pretend to be a distributed system. Simply add the cross-schema foreign keys (`ALTER TABLE sales.order ADD CONSTRAINT fk_cust FOREIGN KEY (customer_id) REFERENCES customer.profile(id)`). The Java code remains decoupled, but the database acts as the ultimate safety net.
*   **Decision B (Microservices Prep): Tombstone Events.**
    If the schemas must never touch (preparing to split to separate databases later), implement **Eventual Consistency via Tombstones**. The `DELETE` command is banned. Instead, emit a `CustomerDeletedEvent`. The `sales` module listens to this event. If it sees the customer has open orders, it rejects the deletion. If safe, it clears PII. The UUID always remains valid in the DB.

## 3. Handling Non-Ledger Mutations

### The Problem
The ledger is heavily restricted (append-only), which is perfect for financial data. However, for standard entities (like fixing a typo in a Customer's name or addressing GDPR deletion requests), you need a strategy. Without DB constraints and with strict audit rules, handling simple CRUD updates/deletes in a DDD way often becomes overly bureaucratic.

### Engineering Solutions
*   **Handling Deletions (GDPR & Mistakes): Soft-Deletes & Scrubbing.**
    Ban the `DELETE` SQL keyword across the entire application (except for the outbox). Every non-ledger entity gets a `deleted_at` column. 
    *   *For mistakes:* Set `deleted_at = NOW()`. Queries filter `WHERE deleted_at IS NULL`.
    *   *For GDPR:* Do not delete the row. Do a "Scrubbing" update. Overwrite `first_name` with `"REDACTED"`, clear the `email`, but keep the UUID and the relational data. This ensures the accounting module doesn't crash trying to render an old invoice.
*   **Handling Updates (Fixing typos): Trigger-Based Audit Tables.**
    For ledgers, append. For regular entities (like `Customer`), allowing standard `UPDATE` queries via JPA is fine, but back it with a Postgres Trigger (e.g., `audit_trigger()`). Every time an `UPDATE` happens, the trigger automatically takes the `old_row` and `new_row`, converts them to JSONB, and dumps them into an append-only `customer_audit_log` table along with the user ID. Developers get easy CRUD; the business gets a cryptographically secure audit trail.
