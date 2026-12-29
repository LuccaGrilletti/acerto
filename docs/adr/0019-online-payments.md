# 19. Online payments: Pix first, confirmed by asking the provider

- Date: 2026-12-28
- Status: Accepted. Efí replaced by Mercado Pago, and mutual TLS by a signature, in [ADR-0020](0020-mercado-pago-as-payment-provider.md)
- Amends: [ADR-0003](0003-session-based-authentication.md) (how the payment webhook is authenticated)

## Context

Customers settle their account outside the system today, and the admin records
each payment by hand. The first customers only get access once they can pay by
Pix and by card in the app. That needs a payment provider, a way to know that
money really arrived, and a way to record it exactly once: a provider may notify
twice, late or never, and a browser coming back from a payment proves nothing.

The provider chosen is Efí. Its rates, published for the Efí Empresas account
and still to be confirmed for the account the business will open, are 1.19% per
Pix and 3.49% per credit card payment. No account exists yet, so the core has to
be built and tested without the provider.

## Decision

- **Efí, Pix first.** Credit card comes later through Efí's hosted payment link,
  so card data never passes through Acerto. Debit card is left out: Efí's API
  documentation covers credit only, and Pix serves whoever would pay by debit.
- **Only a query to the provider confirms a payment.** A webhook, the customer's
  browser or a timer may ask for a check; none of them credits anyone. A
  scheduled job checks the open payments, so a lost webhook only delays the
  confirmation.
- **The webhook is authenticated by mutual TLS**, not by a signature as ADR-0003
  expected, because that is how Efí identifies itself. The other rules of
  ADR-0003 stand: no session, CSRF exemption for that path only, idempotent.
- **An online payment is its own record**, `OnlinePayment`, apart from the
  ledger. The name avoids "charge", which in the ledger is what a client owes.
  Acerto chooses the provider's identifier before calling it, so a lost response
  is resolved by querying that identifier instead of creating another payment.
- **The ledger entry is written once.** The confirmation locks the payment's row,
  checks its status again, appends the ledger payment and marks the row as paid,
  in one transaction. Provider calls happen outside database transactions.
- **Expired is not final.** The job queries once more before expiring a payment.
  If the provider still confirms it later, it becomes paid: the money arrived.
- **What arrived is what is credited.** If the amount received differs from the
  amount asked, the ledger gets the amount received and a warning is logged. The
  fee is a cost of the business and never appears in the client's account.
- **Customers pay their balance, in full or in part**, never more than they owe
  when the payment is created. The limit lives in one place, because the family
  may want customers to pay ahead later. Two open payments may still add up to
  more than the debt; the excess becomes credit (ADR-0006).
- **Orders are still noted on the account** (ADR-0013). Paying while ordering is
  left for a later decision: it needs an answer for the order and its stock when
  the payment never comes.
- **A Pix payment is valid for 30 minutes** from its creation, by configuration.
- **Money taken back outside Acerto gets its own ledger entry type.** Acerto still
  offers no refunds, and cancelling a paid order still leaves credit (ADR-0011).
  But a bank may take a payment back (a disputed card payment, a Pix returned for
  fraud or a bank failure), and the family may return one in Efí's own app. The
  entry raises what the client owes and points to the original payment. It will
  be built with the provider's integration, once its notifications are known.

## Alternatives considered

1. **Trust the content of the webhook.** One request less, but a forged or
   repeated notification would become credit.
2. **Rely on the webhook alone, without the job.** Simpler, but a notification
   lost while the server is down would leave a paid debt open.
3. **Create the ledger entry as pending and confirm it later.** One table less,
   but entries are immutable (ADR-0006) and the balance would include money that
   may never arrive.
4. **Record money taken back as an adjustment.** No new type, but it would hide
   the reason among corrections.

## Consequences

Positive:

- The whole flow runs locally and in tests with a fake provider.
- Repeated, late or missing notifications cannot credit a client twice or never.

Negative:

- A confirmation without the webhook waits for the job's next run.
- Until the new entry type exists, money taken back is recorded by the admin as
  an adjustment.
- The row lock, not a constraint, stops a double credit, so every confirmation
  must go through the same service. A concurrency test guards it.
