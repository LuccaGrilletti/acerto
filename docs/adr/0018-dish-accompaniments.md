# 18. Accompaniments of a dish, included or priced

- Date: 2026-12-27
- Status: Accepted

## Context

Some dishes come with something on the side, such as shoestring potatoes with
stroganoff or cheese with pasta. Customers ask to leave it out, and the business
may want to charge for some of them. The options of ADR-0005 ("sem feijão", "só
mistura", now called "só prato principal") are a fixed list in the code, which
does not fit: the names vary per dish, and the admin has to be able to type them.

## Decision

- **Accompaniments belong to the dish** and are typed by the admin: a name and an
  optional price. The form suggests names already in use, so the same thing keeps
  one spelling on the production list.
- **The price decides how it works.** Without one, it comes with the dish and the
  customer may leave it out. With one, it does not come; the customer adds it and
  pays per meal, in either size.
- **An order item stores only what changed**: "Sem batata palha", or "Com queijo"
  with the price charged. Name and price are snapshots, as for the dish
  (ADR-0007), and the table is append-only. Promotional prices apply to the dish,
  not to its extras.
- **The order form sends what was on the screen**, besides the checked boxes. An
  unchecked box is not sent by browsers, so without this an accompaniment added to
  the dish while a customer orders would be read as left out.
- **An order naming an accompaniment that is gone, or that changed between included
  and priced, is refused** with an explanation. A changed price is caught by the
  total the customer reviewed (ADR-0013).
- **"Só prato principal" takes out rice and beans only.** It does not touch the
  accompaniments, and both can be combined.
- **Production** counts meals with different choices as different lines.

## Alternatives considered

1. **More values in the fixed list of options.** No new table, but every new side
   dish would need a release.
2. **A catalog of accompaniments shared by dishes.** One place to rename, but one
   more screen to maintain for a handful of names; the suggestions give most of the
   benefit.
3. **Storing on the order everything that was served.** Complete, but the kitchen
   and the customer care about the difference, and the plain dish is the usual case.

## Consequences

Positive:

- The admin adds, prices and removes accompaniments without a release.
- Old orders keep their words and values when the dish changes.

Negative:

- Accompaniments are identified by name within the dish, so renaming one while a
  customer is ordering refuses that order once.
- One price for both sizes; a price per size would need another column.
