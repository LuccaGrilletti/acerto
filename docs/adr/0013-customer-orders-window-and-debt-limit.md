# 13. Customer orders: ordering window, debt limit and the ordering screen

- Date: 2026-12-21
- Status: Accepted. Kept by [ADR-0019](0019-online-payments.md) for the first version of online payments: orders stay noted on the account

## Context

Until now only the admin placed orders (ADR-0007), at any time and for any day.
Customers now place their own orders in the customer area (ADR-0012). That
raises questions the admin path never had: until when each offering takes
orders, how a customer pays when the system has no online payment yet, and how
to stop a customer from running up a debt the family cannot follow. Acerto has
no customers yet; the first ones only get access once card and PIX payments
work, so some of the values below are placeholders to build the logic on.

## Decision

- **Each offering has an ordering window.** Stock offerings take customer
  orders until a cutoff of their own day (`stock-cutoff`, 20:00 for now), as
  long as there is stock. Pre-orders close at the deadline stored on the
  offering (ADR-0005). An offering is never open past the customer deadline of
  its day (ADR-0012, 23:30): the cutoff may not be configured after it, and the
  service checks both. Days already past are not orderable; leftovers of past
  days are sold through clearance (ADR-0009).
- **Customer orders are always noted on the account** (pay later). Without
  online payments, the system cannot tell that the customer paid. This is
  revisited when the card and PIX integrations land.
- **A debt limit.** The balance after the order may not exceed `debt-limit`
  (R$ 300 for now, to be set from the customers' real average debt). Credit
  counts in the customer's favour. The client row is locked before the
  offerings, so two orders of the same customer cannot both pass the limit.
- **The rules come from configuration through an interface**
  (`CustomerOrderingSettings`), read once per operation. A future admin
  settings screen replaces only that source.
- **Orders record who placed them** (`placed_by`: `CLIENT` or `ADMIN`). The
  admin path keeps its old behaviour: any day, any time, paid on the spot or
  noted.
- **The ordering screen.** The customer picks one of the days that still have
  something open, then sees every offering of that day with one line per dish
  and size (a stock offering registered with no meals of a size is not sold in
  that size): price (the full price struck through when promotional), what is
  left of stock offerings, or the pre-order deadline. Closed offerings stay
  visible without a quantity field, with the time they closed, and sold-out
  ones say so, so a dish does not silently disappear; a day with nothing left
  offers no review. Modifiers apply to all meals of a line; different
  modifiers for meals of the same dish and size take a second order, which is
  rare. Before placing, the customer reviews the items, the total and the
  balance after the order, and confirms or goes back to change it with the
  meals kept. The review runs every rule of placing and records nothing; the
  chosen meals travel in the review's forms, so the server keeps nothing
  between steps. The screen and the checks share one computation of when an
  offering closes, so the screen never offers what placing would refuse.
- **The confirmation carries the reviewed total.** If a price or promotion
  changed between the review and the confirmation, the order is refused and
  the review is shown again with the new total, so nobody is charged an amount
  they did not see. Stock running out or the window closing in between is
  refused as usual.

## Alternatives considered

1. **One cutoff for everything ("until the day before").** Simple, but stock
   offerings could no longer be sold on their own day, which is when many
   customers decide.
2. **Customers pay on the spot when ordering.** Matches the admin default, but
   with no online payment the system would record payments that may never
   happen.
3. **No debt limit.** Fewer rules, but customers could order without bound and
   the family would only notice at the monthly settlement.
4. **Free item rows on the screen, as in the admin form.** Allows different
   modifiers per meal, but a list of selects is hard to use on a phone, where
   customers will order.
5. **No review step.** One screen less, but the order is immutable and charged
   to the account; seeing the total before confirming avoids mistakes that
   would need a cancellation.

## Consequences

Positive:

- Customers order on their own, within limits the family sets.
- Changing the cutoff or the limit is a configuration change today and a
  screen change later, without touching the rules.

Negative:

- Every customer order adds to the debt until payments are online.
- The R$ 300 limit and the 20:00 cutoff are placeholders and must be reviewed
  before real customers use the app.
- The deadline of a pre-order is global, set when the offering is created; a
  deadline per offering is left for later.
