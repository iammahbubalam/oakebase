# Web backlog

Small things for `web/` deliberately left for later, with enough context to pick them up without
re-deriving them. Backend items stay in `docs/core/BACKLOG.md`. When an item is done, delete it.

---

## Deferred features

- [ ] **Bangla (i18n).** English-only in the scaffold; every user-facing string should still come
      from one place so adding Bangla is a translation job, not a rewrite.
- [ ] **Dark mode.** shadcn/ui supports it; not wired.
- [ ] **Printable invoice / delivery note.** Needed by the business; waits for the VAT decision
      (Mushak 6.3 fields) in `docs/core/BACKLOG.md` → Deferred phases.
- [ ] **Playwright in CI.** Needs Java + Docker in the runner to start the backend; local only for now.
- [ ] **"Holds no longer covered" screen.** When a loss drops stock below what is reserved, the
      order only finds out at delivery (`docs/core/BACKLOG.md` → inventory). A list of such orders is a
      natural first report once the backend exposes it.
