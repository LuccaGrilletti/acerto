# 10. User accounts, e-mail login and single-use access links

- Date: 2026-12-19
- Status: Accepted. Password rules replaced, and login limits added, by [ADR-0015](0015-login-limits-and-password-rules.md)

## Context

ADR-0003 chose session-based form login with two roles, `ADMIN` and `CLIENT`,
but left open who the users are, what they log in with and how a customer gets
a password. Customers are registered by the admin with a name and a phone; they
talk to the business over WhatsApp, and the application sends no e-mail or SMS.
The first admin has to exist before anyone can log in, and credentials may not
live in the repository.

## Decision

- **Users are a separate `users` table**, not columns on `clients`. A user has a
  role, a login e-mail and a password hash. A `CLIENT` user is linked to exactly
  one client and a client has at most one user; an `ADMIN` user has no client.
  The database enforces both rules. Authentication stays out of the client
  model, and admins are not fake clients.
- **The login is the e-mail**, stored trimmed and in lower case, and unique
  regardless of case. It is only an identifier for now: nothing is sent to it,
  so it is not verified.
- **Customers get access through a single-use link.** The admin generates it on
  the client's row and sends it over WhatsApp. Whoever opens it chooses the
  login e-mail and the password; if the client already has a user, the same
  kind of link only sets a new password, which is how "forgot my password"
  works. The link carries 256 random bits; only their SHA-256 hash is stored,
  so a copy of the database does not reveal live links. It expires (48 hours by
  default, in configuration), works once, and generating a new one revokes the
  previous unused ones. Redeeming locks the link row, so two submissions cannot
  both succeed.
- **A deactivated client cannot log in**, and deactivating ends that client's
  open sessions. The balance stays in the ledger untouched; reactivating the
  client restores access. A password reset also ends the user's other sessions.
- **The first admin is created at startup from environment variables**
  (`ACERTO_ADMIN_EMAIL`, `ACERTO_ADMIN_PASSWORD`), only while no admin exists.
  Nothing is seeded by a migration.
- **Passwords:** at least 8 characters and at most 72 bytes (the BCrypt limit),
  with no composition rules, following NIST SP 800-63B. They are hashed with the
  framework's delegating encoder (BCrypt today), so the algorithm can be
  upgraded later without invalidating stored hashes.
- **Authorization in two layers:** URL groups (`/admin/**` for `ADMIN`,
  `/client/**` for `CLIENT`) and method security on the services. In the
  customer area, the client id always comes from the logged-in user, never from
  the request, so a customer cannot read another customer's data by changing an
  id in the URL.
- **Every login failure shows the same message**, whether the e-mail is unknown,
  the password is wrong or the client is deactivated, so the login form does not
  reveal who has an account.

## Alternatives considered

1. **Phone as the login.** Every client already has a unique phone, so no new
   data would be needed. Rejected by preference for e-mail, which is the
   conventional identifier and will be needed if the application ever sends
   messages.
2. **A temporary password set by the admin**, changed at the first login.
   Simpler, but the admin would know a working password and would have to send
   it over chat, where it stays.
3. **Self sign-up.** Without a verified channel, anyone who knows a client's
   phone or name could claim the account.
4. **The admin types the client's e-mail.** Gives the admin control, but a typo
   becomes a wrong login, and the admin would have to collect e-mails first.

## Consequences

Positive:

- No password ever passes through the admin or the chat; a leaked link is
  short-lived and single-use.
- The customer area can trust the session for "who am I" without extra checks
  in each screen.

Negative:

- The link is a bearer secret in a chat. Anyone holding it before it is used
  can claim the account. Expiry, single use and revocation limit that window,
  and the admin sees the e-mail chosen, so a wrong claim is noticed.
- Unverified e-mails: if the application starts sending e-mail, addresses must
  be verified first.
- Ending sessions relies on the in-memory session registry, which fits the
  single instance of ADR-0003. Several instances would need a shared store.
- There is no throttling of login attempts yet. BCrypt slows guessing, but a
  rate limit should come before the customer area is opened to everyone.
