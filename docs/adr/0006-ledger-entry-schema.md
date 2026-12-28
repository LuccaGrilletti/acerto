# 6. Ledger entry schema and money representation

- Date: 2026-12-19
- Status: Accepted. The `DISCOUNT` type was added by [ADR-0009](0009-discounts-promotions-clearance.md); reversals limited to charges and discounts by [ADR-0011](0011-cancellation-keeps-money-as-credit.md)

## Context

ADR-0001 chose an append-only ledger for the client account and left the money
representation and the exact entry schema to implementation time. The business
also needs to: accept payments larger than the debt (customers pay ahead),
record how each payment was made, and record a payment on a date earlier than
the day it is entered.

## Decision

- **Money** is `BigDecimal` in Java and `NUMERIC(10, 2)` in PostgreSQL.
  Amounts with fractions of a cent are rejected, never rounded. The rules live
  in one helper (`Money`) shared with dish prices.
- **One table, `account_entries`,** with a type: `CHARGE`, `PAYMENT`,
  `ADJUSTMENT`, `REVERSAL`.
- **The amount is stored signed, as the effect on what the client owes:**
  charges positive, payments negative, adjustments either. The balance is
  `SUM(amount)`. Callers pass positive amounts for charges and payments; the
  sign comes from the type. Check constraints tie each type to its sign and to
  the columns it uses (payment method only on payments, a reason required on
  adjustments and reversals).
- **A negative balance is a credit.** Overpaying is allowed and later charges
  consume the credit through the same sum.
- **Two times per entry:** `effective_date`, when the fact happened (the
  informed payment date, otherwise the day it was recorded), and `recorded_at`,
  when it was entered. A payment date may be in the past, never in the future.
  "Today" comes from a business `Clock` in the configured zone
  (`acerto.time-zone`).
- **A reversal** points to the entry it cancels (`reverses_entry_id`) and
  carries the opposite amount. A unique constraint allows one reversal per
  entry, and a reversal cannot itself be reversed; further corrections are
  adjustments.
- **Immutability is enforced by the database,** not only by convention: a
  trigger rejects `UPDATE` and `DELETE` on `account_entries`, the entity is
  Hibernate `@Immutable` and has no mutators.
- **The ledger references clients by id** (a foreign key), not through the
  `Client` entity, so the account does not depend on the client aggregate.
- **The `ClientAccount` interface** is the only way in. Reversal takes the
  client id and treats another client's entry as not found.

## Alternatives considered

1. **Positive amounts with the sign derived from the type in queries.** Keeps
   every stored number positive, but each balance query needs a `CASE`, and a
   new type silently breaks any query that forgets it.
2. **Integer cents (`long`).** Avoids decimal arithmetic, but adds conversions
   at every boundary (forms, screens, payment gateway) for no gain, since
   `BigDecimal` with a fixed scale is exact.
3. **A separate payments table.** Natural place for the method and date, but
   the balance would sum across tables and the single ordered history from
   ADR-0001 would be lost.
4. **Immutability by convention only.** Simpler migration, but nothing would
   stop a manual `UPDATE` or a future bug from rewriting history.

## Consequences

Positive:

- The balance is a single indexed sum and cannot drift from the entries.
- History cannot be rewritten even by direct SQL; every correction is visible.
- Credits and late-recorded payments need no special handling.

Negative:

- Tests and maintenance scripts cannot `DELETE` entries; they `TRUNCATE`
  (row triggers do not fire on it). Deleting a client with entries is
  impossible, which matches the rule that clients with history are deactivated.
- That a reversal's amount is exactly the opposite of the original is checked
  in the domain, not by the database.
- The interface returns the `AccountEntry` entity. An event-sourced
  implementation would have to produce the same shape or the interface would
  need its own read type.
