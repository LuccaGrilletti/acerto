# 9. Discounts, promotional prices and clearance sales

- Date: 2026-12-19
- Status: Accepted. Published menus accept other edits since [ADR-0017](0017-editing-a-published-menu.md)

## Context

The admin grants courtesies and discounts to some clients (for helping with
deliveries or with the books), sometimes on the whole balance, sometimes on one
order, fully or partly. Leftover meals of a week are sold off at a lower price,
either by marking down a day's dishes or by putting the week's leftovers on sale
on a day with nothing planned ("saldão"). The admin decides these case by case,
including on menus already on sale. Whether clients should ever hold credit is
still under review, so none of this may create credit.

## Decision

- **Discounts are their own ledger entry type, `DISCOUNT`:** negative, always
  with a reason, explicit in the statement (visible to the admin now and to the
  client once the customer area exists). The order keeps its full price; the
  discount is separate, so the history shows both and discounts can be summed
  per client.
- **On the balance:** a discount may settle the debt but never exceed it. The
  client row is locked while checking, so two concurrent discounts cannot both
  pass.
- **On an order:** linked through `order_discounts` (the ledger stays unaware of
  orders). Discounts on an order add up to at most its total and, like any
  discount, to at most the debt, so a discount on an order already paid is
  refused instead of turning into credit. The order stays active.
- **Cancelling an order also reverses its discounts,** otherwise they would
  linger as undue credit.
- **Promotional prices per offering:** optional P/G prices that override the
  dish price on that day only. They may be set or cleared on a published menu;
  only orders placed afterwards get them. Order items snapshot the charged price
  and, when promotional, the full price (`list_price`), so promotions can be
  measured apart from client discounts.
- **Clearance ("saldão"):** from a week's menu, the admin sees each stock
  offering's leftovers (stock minus active orders), corrects them to what is
  really left, picks a day with no offerings (any week) and a single P/G price.
  Each source offering's stock becomes exactly what was ordered, so the
  leftovers cannot be sold twice; the counted leftovers, summed per dish, become
  stock offerings flagged as clearance on that day, priced through the
  promotional prices. A missing target menu is created and published; an
  existing draft stays a draft. Source offerings are locked as when ordering.

## Alternatives considered

1. **Discount as a lower price in the order item.** Simpler for one order, but
   it hides the full price, cannot express a discount on the balance, and makes
   "how much discount did this client get" a reconstruction.
2. **Courtesy as a reversal of the order's charge.** Already possible and still
   supported by cancellation, but it cannot be partial and does not say it was a
   courtesy.
3. **Allow discounts beyond the debt (credit).** Deferred with the credit
   question; the rule is one comparison and easy to relax.
4. **A separate "clearance" entity with its own stock.** Clearer name, but it
   would duplicate ordering, stock checks with locks, cancellation and the
   production summary, which stock offerings already have.
5. **Keep source stock and only add clearance stock.** No change to the source,
   but the same meal would be sellable twice, since the admin may still order
   for past days.

## Consequences

Positive:

- Every price reduction is explicit and attributable: a discount entry with a
  reason, or a promotional price recorded next to the full price.
- Clearance reuses ordering, stock locking, cancellation and the production
  summary unchanged.
- No path creates credit while that question is open.

Negative:

- Correcting a leftover count is reflected only in the clearance quantities; the
  difference from the registered stock is not stored as its own record.
- A clearance cannot be undone in one step; its offerings can be marked down or
  left unsold, and source stock is not restored automatically.
- Published menus are no longer fully frozen: promotional prices and clearance
  offerings may be added to them. Other edits remain draft-only.
