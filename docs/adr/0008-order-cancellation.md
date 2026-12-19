# 8. Order cancellation as an appended record, tolerant of earlier reversals

- Date: 2026-12-19
- Status: Superseded by [ADR-0011](0011-cancellation-keeps-money-as-credit.md)

## Context

Orders are immutable (ADR-0007), yet clients change plans: they travel, order
the wrong dish, or do not collect. The admin also grants courtesies and
discounts through the account, for example to clients who help with deliveries
or with the books, and sells leftover meals at a promotional price. Those may
reverse an order's charge or payment directly in the ledger, before or instead
of cancelling the order. The admin decides when an order can be cancelled.

## Decision

- **Cancelling appends an `OrderCancellation`** (reason, time, the reversals it
  created) and never changes the order rows. One cancellation per order, by a
  unique constraint; the table is append-only like orders and the ledger.
- **The whole order is cancelled.** To change an item, the admin cancels and
  uses "Duplicar", which opens a new order prefilled from the old one to edit
  before confirming.
- **Ledger effect:** the charge is reversed and, when the order was paid on
  the spot, so is the payment: the money goes back to the client, it does not
  become credit. Both happen in the same transaction as the cancellation.
- **Entries already reversed are skipped, not reversed again.** If the charge or
  the payment was reversed through the account (a courtesy, a discount), the
  cancellation leaves it alone and records a null reversal for it, so the
  screens can show that the charge had been reversed before. The account asks
  `ClientAccount.isReversed` first instead of catching a failed reversal, since
  an exception crossing a transactional method marks the whole transaction for
  rollback.
- **Stock is freed by the query:** remaining stock ignores cancelled orders.
- **The admin may cancel at any time,** before or after the delivery day.
  Rules for clients cancelling on their own are pending, together with the
  ordering cutoff.

## Alternatives considered

1. **A status column on the order.** Simple to query, but it breaks the
   append-only guarantee and loses when and why it changed unless another
   table records it anyway.
2. **Block reversing an order's entries through the account** (only cancel
   can undo them). Keeps every undo in one place, but removes the admin's
   freedom to grant courtesies and discounts on specific orders.
3. **Cancellation fails when an entry was already reversed.** Safe, but it
   would leave an order that cannot be cancelled after a courtesy.
4. **Partial cancellation of items.** Closer to some requests, but needs
   partial reversals of a charge, which the ledger does not have; cancel plus
   duplicate covers it.

## Consequences

Positive:

- Every cancellation is explained: reason, time and the reversals it created,
  or the fact that the money had already been settled another way.
- Courtesies and discounts given through the account stay compatible with
  cancelling; nothing is reversed twice.
- Stock comes back immediately without touching stored quantities.

Negative:

- Discounts and courtesies are not categorized yet; they are plain reversals or
  adjustments with a reason. Tracking them per client is the next topic.
- An order whose charge was reversed through the account still shows as active
  until it is cancelled; the list does not yet flag that.
- A concurrent manual reversal between the check and the cancellation makes
  the cancellation fail on a unique constraint; the admin retries.
