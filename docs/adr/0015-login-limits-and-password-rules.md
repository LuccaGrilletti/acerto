# 15. Login limits, password rules and password change

- Date: 2026-12-22
- Status: Accepted. Replaces the password rules of [ADR-0010](0010-user-accounts-and-access-links.md)

## Context

ADR-0010 left the login without a limit of attempts, to be added before the
customer area opens to everyone. A single counter does not work. Per e-mail
alone, anyone who knows an address can lock its owner out, the admin included.
Per IP address alone, customers on the same mobile carrier, who share
addresses, would block each other, or the limit would be too loose to protect
one account.

Limits per account also do not stop someone trying one common password on many
accounts, and `12345678` was an accepted password. And the admin, who cannot
receive an access link, had no way to change a password that leaked.

## Decision

- **Three counters of failures**, in `application.yaml`:

  | Counter | Failures | Window | Stops |
  |---|---|---|---|
  | e-mail and network | 5 | 15 min | ordinary guessing, without affecting the owner elsewhere |
  | network | 50 | 15 min | one source trying many accounts |
  | e-mail | 50 | 1 h | one account attacked from many networks |

  A network is an IPv4 address or an IPv6 /64, the block one subscriber usually
  holds. The numbers are a starting point, not measured, to be reviewed with
  dedicated tests and real use.
- **The attempt is counted before the password is checked** and given back if it
  succeeds, so parallel requests cannot pass a limit together, and a refused
  attempt costs no query and no BCrypt hash. Windows are fixed: attempts made
  while refused do not extend them. An outage of ours counts nothing.
- **A success clears only the e-mail on that network.** Clearing the network
  would let an attacker with an account of their own reset it at will.
- **A refusal has its own message** and applies to the right password and to
  unknown e-mails alike, so it does not reveal who has an account. Resetting the
  password with an access link lifts the limits of that e-mail.
- **Counters are in memory** (Caffeine, bounded), like the session registry.
- **Behind the reverse proxy, the address comes from Tomcat's valve**
  (`forward-headers-strategy: native` in the `prod` profile), which believes only
  proxies on private addresses. The proxy must append to `X-Forwarded-For` and
  the application's port must not be reachable from the internet.
- **Passwords have at least 10 characters**, for admins and customers, and are
  refused when they are in a list of common passwords shipped with the
  application, or are only the login or an obvious word with digits and symbols
  (`Senha@2026`). The list of words is ours and short, because the list of
  passwords is international: the name of the service, football clubs and other
  words common in Brazil, compared without accents. There are still no composition rules and no periodic change.
  Passwords already stored keep working.
- **Any logged-in user can change their password.** The current one is asked
  again and counts toward the same limits; the user's other sessions end.
- **The first refusal of each window is logged** with the network and never with
  the typed e-mail, because people sometimes type a password in that field.

## Where this departs from NIST SP 800-63B-4

The list of common passwords, the absence of composition rules and of periodic
change, and comparing whole passwords follow it. Two points do not:

- It asks for 15 characters when the password is the only factor, and allows 8
  only together with a second one. We chose 10, as a balance with the effort for
  customers.
- It caps consecutive failures at 100 per account and then disables the password
  until it is rebound. Our limits expire instead, so a persistent attack from
  many networks gets up to 1,200 guesses a day on one account. Disabling would
  hand attackers a permanent lockout, and nobody could send the admin a link.

## Alternatives considered

1. **Locking the account until someone unlocks it.** Turns the protection into a
   way to take the business offline.
2. **Counters in PostgreSQL.** They would survive a restart and serve several
   instances, at the cost of a write for every attempt, attacks included. Not
   worth it with a single instance.
3. **Limits in the proxy only.** It sees addresses but not e-mails or whether a
   login failed. It can be added on top.
4. **An online service of leaked passwords.** A larger list, but a dependency on
   a third party at sign-up.
5. **CAPTCHA.** A third-party script, against the content security policy, and a
   burden on every customer.

## Consequences

Positive:

- Guessing is slow, spraying common passwords gains little, and locking the owner
  out takes an attack from many networks rather than a few wrong attempts.

Negative:

- The limit per e-mail can still lock the owner out for up to an hour under such
  an attack. Recognizing devices that already logged in would fix it.
- Restarting the application clears the counters.
- Customers behind one shared address share its limit.
- There is no second factor. It should be reconsidered for the admin before
  online payments.
