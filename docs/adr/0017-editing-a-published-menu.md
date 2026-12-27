# 17. Editing a published menu within what its orders allow

- Date: 2026-12-27
- Status: Accepted. Replaces the rule of [ADR-0005](0005-weekly-menu-sale-modes.md) that published menus cannot be edited

## Context

ADR-0005 froze a menu once published, and foresaw that this might have to
change. In use, a single typing mistake blocks the whole week: there is one
menu per week, a published one could not be corrected, and no menu can be
deleted. At the same time customers may already have ordered, and order items
point to their offering and are never deleted (ADR-0007).

## Decision

- **A published menu is edited in place.** It does not go back to draft, and
  changes are valid at once.
- **Adding a dish** is always allowed, under the same rules as in a draft.
- **Fixed quantities** go up or down, but never below what is in active orders.
- **Removing an offering** is allowed only if it never had an order. A cancelled
  order counts, because its items still point to the offering. Changing the dish
  or the sale mode is removing the offering and adding another.
- **Closing sales** is the way out for an offering with orders: it leaves the
  order screens and refuses new orders, from customers and the admin alike,
  while its orders stay valid. Sales can be reopened, since the same dish cannot
  be added twice to a day.
- **Every change to an offering locks its row first**, the lock that placing an
  order takes, so the two run one after the other and neither decides on stale
  numbers.
- **The menu asks about orders through an interface it owns** (`OfferingOrders`),
  implemented on the order side, so the menu does not depend on orders.

## Alternatives considered

1. **Sending the menu back to draft.** One rule for all edits, but the week would
   disappear for customers during the correction, orders included.
2. **Cancelling the orders of a removed offering.** It would touch customers'
   accounts as a side effect of a menu edit; cancelling stays a decision taken
   order by order.
3. **Lowering the quantity to what was ordered instead of closing sales.** No new
   column, but it does not work for pre-orders, and a cancellation would put the
   meal back on sale.

## Consequences

Positive:

- A mistake in a published menu is corrected in seconds, without losing orders.
- The history stays readable: an offering with orders is never deleted.

Negative:

- A customer reviewing an order may find the dish gone or closed when confirming;
  the order is refused with an explanation.
- An offering whose only order was cancelled stays on the menu, closed.
