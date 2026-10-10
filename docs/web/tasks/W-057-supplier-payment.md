
- **Slice C: same; money documents stay organization-level.**

## Completion notes (plan D2, 2026-10-10)
Built per plan D2. **Record payment** from the invoice page or direct purchase page (shown while something is owed and the user may pay), or Payments → Record payment → choose from everything still owed (invoices and direct purchases, oldest first) → `/purchasing/payments/new?documentType=&documentId=`. The document fixes supplier and branch; the amount is pre-filled with the whole outstanding balance ("Pay in full" restores it), must be above 0 and not above what is owed; method, reference, paid-on (organization clock), memo. `ALLOCATION_EXCEEDS_REMAINING_BALANCE` is explained on the amount. Tests: schema (incl. the audit's survivor mutation, zero amount), form component (5), e2e: pay in two parts → *Partially paid* → *Paid*, no payment button left, "Nothing is waiting to be paid".
