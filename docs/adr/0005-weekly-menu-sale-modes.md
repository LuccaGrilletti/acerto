# 5. Weekly menu built from a dish catalog, with stock and pre-order offerings

- Date: 2026-12-18
- Status: Accepted. Editing after publishing replaced by [ADR-0017](0017-editing-a-published-menu.md); accompaniments added by [ADR-0018](0018-dish-accompaniments.md)

## Context

Each week the business offers a few dishes, sometimes several on the same day.
The same dishes come back week after week, each with a price per size (P and
G) and its own set of allowed modifiers ("sem feijão", "só mistura"). Some days
are cooked in a fixed quantity decided in advance; others are made to order,
and orders must close before cooking starts. Customers should only see a menu
once the admin has finished putting it together.

## Decision

- **Dishes form a catalog** (`Dish`), kept apart from menus. A dish has a price
  per size and the optional modifiers it allows; size applies to every dish.
  Dishes are deactivated, never deleted.
- **A weekly menu** (`WeeklyMenu`, Monday to Sunday, one per week) is an
  aggregate root that owns its **offerings** (`MenuOffering`): a dish on a day.
  All week-wide rules (date inside the week, active dish, no dish twice on a
  day) are checked by the menu, and backed by database constraints.
- **The sale mode is chosen per offering:**
  - `STOCK`: fixed numbers of P and G meals (zero or more each, at least one in
    total).
  - `PRE_ORDER`: made to order until a deadline, which must not be after the
    offering's day.
- **The pre-order deadline comes from a policy in configuration**
  (`acerto.menu.pre-order.days-before` and `closing-time`, default 23:59 of the
  previous day). It is computed when the offering is added and **stored on the
  offering**, so changing the policy never moves a deadline already announced.
- **Menus are drafts until published.** Published menus cannot be edited.
- **Deactivating a dish removes it from draft menus** and leaves published ones
  untouched. `DishService` publishes a `DishDeactivated` event that the menu
  side handles in the same transaction, so the dish side does not depend on
  menus.
- **Times are business-local** (`LocalDateTime`, `TIMESTAMP` without time zone).
  The business runs in a single time zone, and "23:59 of the previous day" is a
  local wall-clock rule.
- **Remaining stock will not be stored.** When orders exist, it is derived as
  fixed quantity minus quantities ordered, in line with ADR-0004, and orders
  will lock the offering row while checking it, so two customers cannot take the
  last meal at the same time.

## Alternatives considered

1. **Dishes defined inside each menu.** Simpler tables, but prices and
   modifiers would be retyped every week, and the same dish would exist many
   times under slightly different names.
2. **One sale mode for the whole week.** Fewer choices on screen, but it does
   not match weeks that mix a fixed-quantity day with a made-to-order day.
3. **Deadline typed by the admin for each offering.** Most flexible, but it is
   repetitive and error-prone for a rule that is the same almost every time. A
   per-offering override can still be added later, because the deadline is
   already stored per offering.
4. **Deadline computed on read from the policy.** No stored value, but changing
   the configuration would silently move deadlines customers have already seen.
5. **`Instant` / `TIMESTAMP WITH TIME ZONE`.** Correct for systems spread over
   several zones, but here every rule is local wall-clock time; storing instants
   would force a zone conversion on every check with no gain.

## Consequences

Positive:

- Dishes are registered once and reused; menus stay quick to build.
- The deadline rule changes in configuration, without code changes or
  rewriting history.
- Rules live in the aggregate and are repeated as database constraints, so
  neither a bug nor a manual insert can store an invalid offering.

Negative:

- Published menus are frozen. Once orders exist, editing an offering that has
  no orders yet may be needed; that will be a deliberate change to the rule.
- A dish reactivated after being deactivated does not come back to the drafts
  it left; the admin adds it again.
- If the business ever operates across time zones, stored times must be
  migrated to instants.
