# 20. Mercado Pago as the payment provider

- Date: 2026-12-29
- Status: Accepted
- Amends: [ADR-0019](0019-online-payments.md) (the provider, how the webhook is authenticated and how the provider's identifier is chosen)

## Context

ADR-0019 chose Efí before any account existed. Nothing specific to Efí was
built: the core runs with a fake provider behind `PaymentGateway`. Changing the
provider now costs little; after an integration it would not.

The published rates, still to be confirmed for the account the business will
use, are:

| | Efí | Mercado Pago |
|---|---|---|
| Pix | 1.19% | 0.99% |
| Credit card, one payment | 3.49%, received within 31 days | 4.98% at once, 4.49% in 14 days, 3.98% in 30 days |

Mercado Pago is cheaper for Pix and dearer for cards. The project puts Pix first,
in line with what its end users expect: most payments should be Pix, and receiving
card payments at once is worth the higher rate. How many customers would pay by
card is not known yet.

Efí needs one API for Pix, another for cards, and mutual TLS in the reverse
proxy for the webhook. Mercado Pago creates both kinds of payment through one
API, Orders, and signs its webhook.

The Orders API was tried with test credentials on 2026-12-29:

- A Pix was created without the payer's address, which the API reference says is
  required, and came back with its "copia e cola".
- Querying an order worked with test credentials, which the reference says are
  not supported. A paid order has the amount received and the Pix end-to-end id,
  but no approval time.
- Repeating a creation with the same idempotency key and body returned the same
  order. The same key with another body was refused with a 409.
- Searching by our own reference found the order, without the end-to-end id.

## Decision

- **Mercado Pago, through the Orders API**, for Pix and for credit card. Pix
  still comes first.
- **Pix uses Checkout Transparente.** The customer stays in Acerto and gets the
  code on the current page.
- **Credit card uses Checkout Pro**, later. The customer pays on Mercado Pago's
  page, so card data still never passes through Acerto. Only credit card is
  offered there, in one payment. Debit card stays out, as in ADR-0019.
- **The webhook is authenticated by its HMAC signature**, as ADR-0003 first
  expected, and not by mutual TLS. It still only asks for a check: a query to the
  provider remains the only thing that confirms a payment.
- **Acerto's identifier is sent as the order's external reference and as the
  idempotency key.** Mercado Pago creates its own order id, which Acerto stores
  and uses for queries. After a lost response, the same request is sent again and
  returns the order that already exists.
- **The request must be identical when repeated.** The validity sent is therefore
  the configured one, not the time left. It is at least 30 minutes, the minimum in
  the Pix guide, even though the test environment accepted 29.
- **The payer's e-mail is sent to Mercado Pago**, because Orders requires it for
  Pix. It is the e-mail the customer logs in with, and nothing else about the
  customer is sent.
- **The order's last update is taken as the payment time**, converted from UTC to
  the business time zone, since there is no approval time.

The rest of ADR-0019 stands.

## Alternatives considered

1. **Stay with Efí.** Cheaper for cards, but dearer for Pix, with two APIs and
   mutual TLS to operate.
2. **Checkout Pro for Pix too.** Less to build, but it takes the customer out of
   the app to copy a code that Acerto can show.
3. **Checkout Bricks for cards.** It keeps the customer in the app, but needs a
   third-party script, a looser content security policy and the legacy Payments
   API.

## Consequences

Positive:

- One API and one kind of credential for Pix and cards.
- No client certificates in the reverse proxy.
- A lost response is resolved by repeating the request, without risk of a second
  payment.

Negative:

- Card payments cost more than with Efí. If cards become a large share, the rates
  should be compared again.
- The customer's e-mail goes to a third party. The privacy and data use notice,
  still to be built, must say so.
- The payment date is an approximation.
- `PaymentGateway` and the `online_payments` table must change: the order id, the
  payer's e-mail and a fixed validity.
- Mercado Pago advises against querying orders instead of using the webhook. The
  job stays as the safety net, but should run less often once the webhook exists.
- Expiry, refunds, disputes, the webhook, Checkout Pro and a real payment have not
  been tried yet.
