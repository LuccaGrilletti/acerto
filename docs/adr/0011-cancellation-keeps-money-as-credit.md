# 11. Cancelling keeps the money as credit; no manual reversals

- Date: 2026-12-19
- Status: Accepted. Money taken back by a bank or by the provider gets its own entry type in [ADR-0019](0019-online-payments.md)
- Supersedes: [ADR-0008](0008-order-cancellation.md)

## Context

ADR-0008 made cancellation reverse an order's charge and, when it was paid on
the spot, its payment: the money went back to the client. It also let the admin
reverse any entry through the account, for courtesies or to fix mistakes, and
made cancellation skip entries already reversed that way.

The business does not hand money back. Clients pay ahead or overpay and settle
later, and the family wants anything paid to stay with the client as credit,
used on the next orders. Courtesies now have their own entry (`DISCOUNT`,
ADR-0009), so the manual reversal is no longer needed for them, and keeping it
left two ways of undoing the same thing.

## Decision

- **Money received never goes back.** A payment is never reversed, whether by
  cancelling or by hand. Paying more than owed, or cancelling a paid order,
  leaves credit.
- **Cancelling reverses the order's charge and its discounts, and nothing
  else.** It still appends an `OrderCancellation` with the reason and the charge
  reversal, never touches the order rows, and frees the stock. Discounts go with
  the charge, otherwise they would turn into credit the client never paid.
- **There is no manual reversal.** The account screen no longer offers it.
  `ClientAccount.reverse` stays as the mechanism of cancellation, and the
  ledger itself refuses to reverse anything but a charge or a discount, so the
  rule holds even if another caller appears.
- **Mistakes are corrected with an adjustment,** which has a sign and an
  internal reason. A discount is not a correction tool: it cannot exceed the
  debt, so it cannot undo a payment entered on the wrong client, and it would
  count as a courtesy in the client's history.
- **Reversals are shown as "Cancelamento".** The entry type keeps its stored
  name, `REVERSAL`.
- **History is kept.** Cancellations recorded under ADR-0008 may point to a
  payment reversal or have none for the charge. The new database rules (charge
  reversal required, no payment reversal) are `NOT VALID` constraints, which
  check new rows only, and the old column stays in the append-only table.

## Alternatives considered

1. **Keep returning the money on cancellation.** Matches a shop that refunds,
   which this business is not, and forces the admin to settle a refund outside
   the system.
2. **Keep the manual reversal for corrections.** Flexible, but it can undo a
   payment, the one thing this decision forbids, and it duplicates both the
   adjustment and the cancellation.
3. **Drop the old payment reversal column.** Simpler schema, but it would erase
   part of the history of cancellations already recorded.

## Consequences

Positive:

- One way to undo an order, one way to correct a balance, one way to give a
  courtesy; each shows up under its own label in the statement.
- Cancellation no longer needs to know what was reversed before, so the
  tolerance code of ADR-0008 is gone.

Negative:

- A client who really wants their money back is handled outside the system,
  and the admin records it as an adjustment.
- Credit can grow without limit; nothing expires it (by decision, see the open
  questions recorded with the business).
