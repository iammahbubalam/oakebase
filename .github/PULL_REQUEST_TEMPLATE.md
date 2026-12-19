## What and why

<!-- What this changes, and the problem it solves. Link the issue or plan: "Closes #123", "Plan: docs/core/plans/NN-name.md". -->

## How a reviewer can verify it by hand

<!-- A curl call, an SQL query or steps in the web app — not only "run the tests". -->

## Checklist

- [ ] I have signed the [CLA](../CLA.md) (first pull request only).
- [ ] `make verify` passes (backend), and `cd web && pnpm check` passes (if the web app changed).
- [ ] New behaviour has a test that fails without the change.
- [ ] Schema changes are a **new** `V<n>__*.sql` migration; no applied migration was edited.
- [ ] New error codes, permissions or settings: the catalogs in `docs/core/api/` are regenerated.
- [ ] API changes: the web client is regenerated (`pnpm gen:api`).
- [ ] No secret, credential or personal data is in the change.
