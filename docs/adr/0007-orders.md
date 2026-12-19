# 7. Immutable orders, derived stock and pay on the spot by default

- Date: 2026-12-19
- Status: Accepted

## Context

Customers order meals for specific days of a published weekly menu, often
for the whole week at once, several items per day. Some offerings have a fixed
number of P and G meals (ADR-0005), so two orders must never sell more than
exists. Most customers pay when they collect; some have it noted on their
account to pay later (ADR-0001, ADR-0004). For now only the admin places
orders, choosing the client.

## Decision

- **An order is one client, one delivery day and one or more items.** An item
  is an offering in a size (P/G), with modifiers allowed by the dish ("só
  mistura" excludes "sem feijão") and a quantity. A client may have several
  orders on the same day.
- **Orders are immutable.** The item snapshots the dish name and the unit price
  of its size. `@Immutable` entities plus database triggers reject `UPDATE`
  and `DELETE`. A future cancellation will be a separate record plus a ledger
  reversal, so the order rows themselves never change.
- **Only published menus can be ordered from,** and every item must belong to
  the order's day.
- **Remaining stock is derived,** never stored: fixed quantity minus the sum
  ordered for that offering and size.
- **Overselling is prevented with a row lock.** Placing an order locks the
  offerings involved (`SELECT ... FOR UPDATE`, in id order to avoid deadlocks)
  before summing what was ordered, so a concurrent order for the same offering
  waits and then sees the first one.
- **Paying on the spot is the default.** Placing an order always appends a
  charge; unless the admin marks it to pay later, it also appends a payment of
  the same amount with the chosen method. The order references both ledger
  entries. Order and entries commit or roll back together.
- **The admin may order at any time,** including after a pre-order deadline or
  for a past day (recording what a client took). The deadline from ADR-0005
  will apply to orders placed by customers themselves.

## Alternatives considered

1. **One order per client and day, edited as needed.** Matches "the order for
   Monday", but editing breaks immutability and the price snapshot, and would
   require adjusting the ledger on every edit.
2. **A stored remaining-stock counter on the offering.** Faster reads, but it
   duplicates what the order items already say and can drift on any bug; the
   sum over a handful of rows is cheap.
3. **Optimistic locking (a version on the offering).** Avoids holding row
   locks, but the stock check reads other rows (order items), which a version
   on the offering does not protect unless every order also writes to the
   offering; conflicts would surface as retries to handle.
4. **Pay later as the default.** Fewer clicks for regular customers, but it
   does not match how most orders are settled and risks forgetting to record
   payments that were actually made.

## Consequences

Positive:

- Stock cannot be oversold even under concurrent orders; a test that runs two
  orders for the last meal at once fails without the lock.
- History is reliable: what a client ordered and paid is never rewritten.
- The ledger explains every order: one charge, and a payment when paid on the
  spot.

Negative:

- A mistaken order cannot be fixed in place; it needs the cancellation flow
  (next step) and a new order.
- Orders for the same offering are serialized while placing. At the volume of
  a family business this is negligible.
- The admin form has a fixed number of item rows because the screens use no
  JavaScript yet; a larger order is split into two orders.
