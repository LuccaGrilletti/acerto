# 12. Customer area: statement labels, pickup confirmation and the 23:30 deadline

- Date: 2026-12-19
- Status: Accepted

## Context

Customers log in (ADR-0010) to see their account and orders. Orders are placed
by the admin for now and are immutable (ADR-0007); cancelling keeps the money as
credit (ADR-0011). Two questions came with the customer area: what of the
ledger a customer may see, since the admin writes reasons for adjustments and
discounts that are meant for the family only; and until when a customer may
cancel, when the business has no record of whether a meal was picked up.

## Decision

- **The customer's statement is a projection, not the ledger.** The customer
  area builds lines with a date, a label and an amount: order charges keep the
  text the system writes ("Pedido para ..."), payments show their method, and
  adjustments, discounts and cancellations show only "Ajuste", "Desconto",
  "Pedido cancelado" or "Desconto cancelado". The page never receives a ledger
  entry, so a reason cannot leak by a template mistake. Order discounts appear
  as an amount, without reason; promotional items show the full price struck
  through.
- **The customer confirms the pickup ("Retirei").** It is allowed from the
  delivery day on, also after the deadline. One confirmation is enough; the
  admin does not have to confirm it too.
- **The customer may cancel until 23:30 of the delivery day**
  (`acerto.order.customer-deadline`), unless the order was picked up. The
  payment stays as credit, as in any cancellation.
- **Orders without an answer go to the admin.** After the deadline, an order
  with neither a pickup nor a cancellation enters the admin's queue. The admin
  checks who picked up and either records the pickup or cancels the order. The
  charge stands until then: silence never cancels an order, so a forgotten tap
  does not turn a meal into credit.
- **Pickups are an append-only record** (`order_pickups`, one per order) saying
  who confirmed it, the customer or the admin. Cancellations now record who
  cancelled. Confirming and cancelling lock the order row, so they cannot both
  succeed.
- **Ownership is checked twice.** The client id always comes from the session;
  the customer-facing services take it as a parameter and method security
  requires it to be the logged-in customer's. An order of another client is
  treated as not found. The ledger lets a customer reverse charges of their
  own account, which only happens through a cancellation that passed the rules
  above.

## Alternatives considered

1. **Double confirmation (customer and admin).** More certainty, but every
   order would need two actions, and it leaves open what happens when they
   disagree. Rejected in favour of one confirmation plus the admin's queue.
2. **Cancel automatically when the customer does not answer.** Simple, but a
   customer who picked up and forgot to tap would get the meal for free, as
   credit, and customers would learn that silence pays.
3. **Treat silence as picked up.** Avoids losses but hides real no-shows; the
   queue lets the admin decide with what they saw.
4. **Show the ledger as it is.** Less code, but internal reasons such as "helped
   with the delivery" would reach the customer.

## Consequences

Positive:

- The customer sees everything that affects their balance, and nothing written
  for the family.
- No order is left undecided: it is picked up, cancelled, or waiting in the
  admin's queue.

Negative:

- Orders of customers who do not use the app all reach the queue. A way to
  settle a whole day at once may be needed when the app is in use.
- The customer is only reminded inside the app; push notifications are a
  separate step.
- Customers do not place orders themselves yet; the ordering cutoffs are still
  to be built.
