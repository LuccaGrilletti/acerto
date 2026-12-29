# Acerto

A small web app to manage orders and payments for a family home-cooked meal ("marmita") business.

Customers pick up meals throughout the month and settle everything at once, so the balance owed per customer has to be tracked reliably. Today this is done with notes and WhatsApp messages. Acerto replaces that with a proper record of orders, payments and outstanding balances.

> **Status:** in development. The admin and customer areas work end to end, including customers placing their own orders; deployment and online payments come before real use.

## Goals

- **Admin area:** edit the weekly menu, register orders, record payments, see who owes what.
- **Customer area:** place orders from the published menu, see recent orders and the balance, confirm pickups.
- **Focus on backend and business rules.** The UI is server-rendered and intentionally simple.

## Tech stack

| Area | Choice |
|---|---|
| Language / build | Java 25, Maven |
| Framework | Spring Boot 4.2 (Web MVC, Data JPA, Validation, Security) |
| Views | Thymeleaf, Pico CSS (classless, served from the app), session-based authentication |
| Database | PostgreSQL 17 (Docker Compose for local development) |
| Migrations | Flyway |
| Tests | JUnit, Testcontainers, Playwright with axe (browser and accessibility), JaCoCo |
| Production | Docker Compose with Caddy for HTTPS |
| Other | Lombok, Caffeine (login limits, in memory) |

## Domain model

`Client`, `UserAccount`, `Dish`, `WeeklyMenu` and its `MenuOffering`s, `Order` and its `OrderItem`s, and the client account ledger (charge, payment, adjustment, discount and reversal entries).

Design decisions:

- **The balance is never stored.** It is derived from the client account ledger: charges minus payments and discounts, plus signed adjustments and reversals. This avoids the two values drifting apart ([ADR-0004](docs/adr/0004-derived-account-balance.md)).
- **Payments are decoupled from orders.** A payment reduces the client's overall balance instead of settling a specific order, which matches how payments actually happen. "Pay on the spot" is a charge and a payment appended together.
- **The account is an append-only ledger.** Entries are never edited or deleted (a database trigger enforces it); mistakes are fixed with adjustment entries, keeping an auditable trail. The rest of the system talks to it through an interface ([ADR-0001](docs/adr/0001-client-account-as-append-only-ledger.md), [ADR-0006](docs/adr/0006-ledger-entry-schema.md)).
- **Orders are immutable and pay on the spot by default.** Each order is one client and one day with N items; it appends a charge to the ledger and, unless noted to pay later, a payment. Remaining stock is derived from the items, and concurrent orders cannot oversell thanks to a row lock ([ADR-0007](docs/adr/0007-orders.md)).
- **Cancelling an order appends a cancellation** and reverses its charge and discounts; the payment is never reversed, so money received stays with the client as credit. The stock comes back ([ADR-0011](docs/adr/0011-cancellation-keeps-money-as-credit.md), which supersedes [ADR-0008](docs/adr/0008-order-cancellation.md)).
- **Discounts and courtesies are explicit ledger entries**, on the balance or on an order, never beyond the debt. Days can have promotional prices, and a week's leftovers can be put on a clearance sale ("saldão") on an empty day ([ADR-0009](docs/adr/0009-discounts-promotions-clearance.md)).
- **Paying more than owed leaves a credit**, and payments record their method and the date they were made, which may be earlier than the day they are entered.
- **Prices are snapshotted** in each order item, so changing the menu never rewrites history.
- **Menus are built from a dish catalog.** Each offering (a dish on a day) is sold either from fixed P/G stock or by pre-order until a configurable deadline (default 23:59 of the previous day). Menus are drafts until published ([ADR-0005](docs/adr/0005-weekly-menu-sale-modes.md)), and a published menu can still be corrected within what its orders allow ([ADR-0017](docs/adr/0017-editing-a-published-menu.md)). A dish may have accompaniments, included or charged as extras ([ADR-0018](docs/adr/0018-dish-accompaniments.md)).
- **Clients with history are deactivated, not removed.**
- **Customers place their own orders**, always noted on the account. Stock offerings take orders until a cutoff of their day (20:00 for now), pre-orders until their deadline, and never past the customer deadline; the balance after an order may not exceed a debt limit (R$ 300 for now) ([ADR-0013](docs/adr/0013-customer-orders-window-and-debt-limit.md)).
- **Customers pay their balance online, in full or in part.** Development uses a fake provider that moves no money and is refused in production. Mercado Pago creates and queries Pix payments through its Orders API, but production keeps online payments off until its webhook and the privacy notice exist and a real payment has been tried. Only a query to the provider confirms a payment, and a row lock makes sure it credits the client once ([ADR-0019](docs/adr/0019-online-payments.md), [ADR-0020](docs/adr/0020-mercado-pago-as-payment-provider.md)).
- **Customers see their own account and orders.** Their statement is a projection with labels and amounts, never the reasons the admin wrote. They confirm a pickup ("Retirei") or cancel until 23:30 of the delivery day; orders left without an answer go to the admin's queue, and silence never cancels an order ([ADR-0012](docs/adr/0012-customer-area-pickups-and-deadline.md)).
- **Logins are users separate from clients.** The admin sends a client a single-use, expiring link over WhatsApp, and the client chooses their login e-mail and password there; the same kind of link resets a forgotten password. Only the link's hash is stored. Deactivating a client blocks the login and ends open sessions ([ADR-0010](docs/adr/0010-user-accounts-and-access-links.md)).
- **Failed logins are limited** per e-mail and network, per network and per e-mail, so guessing is slow but a stranger cannot easily lock someone out. New passwords need 10 characters and cannot be common ones; any user can change their own ([ADR-0015](docs/adr/0015-login-limits-and-password-rules.md)).

## Architecture

- Packages are organized by feature (`client`, `menu`, `order`, `account`, ...), not by technical layer.
- Pragmatic hexagonal approach: the JPA entity doubles as the domain model and carries its own invariants, and ports are introduced only at real boundaries, such as the client account and the payment gateway ([ADR-0002](docs/adr/0002-jpa-entity-as-domain-model.md)).
- Authentication is session-based with Spring Security, with CSRF protection on; the payment webhook will be authenticated by its signature, not by session ([ADR-0003](docs/adr/0003-session-based-authentication.md), [ADR-0020](docs/adr/0020-mercado-pago-as-payment-provider.md)). Authorization is checked twice: on URL groups (`/admin/**`, `/client/**`) and with `@PreAuthorize` on the services, where a customer may read only their own account.
- Business rules live in services and entities, never in controllers, so a REST layer can be added later without rework.
- Pages are mobile first and share Thymeleaf fragments; styles come from Pico CSS and one small stylesheet, both served by the app, so the content security policy allows no third-party or inline code ([ADR-0014](docs/adr/0014-mobile-first-layout-with-pico.md)). Colours, fonts and the illustration are described in [ADR-0016](docs/adr/0016-visual-identity.md).
- Schema is owned by Flyway; Hibernate runs with `ddl-auto: validate`.
- Planned experiment: an event-sourced implementation of the client account with Axon Framework (open-source modules only), on a separate branch and compared against the ledger once the first version is in use.

## Architecture decision records

Decisions and their trade-offs are recorded in [`docs/adr`](docs/adr):

| ADR | Decision |
|---|---|
| [0001](docs/adr/0001-client-account-as-append-only-ledger.md) | Client account as an append-only ledger (event sourcing deferred to an experiment) |
| [0002](docs/adr/0002-jpa-entity-as-domain-model.md) | JPA entity as the domain model |
| [0003](docs/adr/0003-session-based-authentication.md) | Session-based authentication with Spring Security |
| [0004](docs/adr/0004-derived-account-balance.md) | Derived account balance, decoupled from orders |
| [0005](docs/adr/0005-weekly-menu-sale-modes.md) | Weekly menu built from a dish catalog, with stock and pre-order offerings |
| [0006](docs/adr/0006-ledger-entry-schema.md) | Ledger entry schema and money representation |
| [0007](docs/adr/0007-orders.md) | Immutable orders, derived stock and pay on the spot by default |
| [0008](docs/adr/0008-order-cancellation.md) | Order cancellation as an appended record, tolerant of earlier reversals (superseded by 0011) |
| [0009](docs/adr/0009-discounts-promotions-clearance.md) | Discounts, promotional prices and clearance sales |
| [0010](docs/adr/0010-user-accounts-and-access-links.md) | User accounts, e-mail login and single-use access links |
| [0011](docs/adr/0011-cancellation-keeps-money-as-credit.md) | Cancelling keeps the money as credit; no manual reversals (supersedes 0008) |
| [0012](docs/adr/0012-customer-area-pickups-and-deadline.md) | Customer area: statement labels, pickup confirmation and the 23:30 deadline |
| [0013](docs/adr/0013-customer-orders-window-and-debt-limit.md) | Customer orders: ordering window, debt limit and the ordering screen |
| [0014](docs/adr/0014-mobile-first-layout-with-pico.md) | Mobile-first layout with Pico CSS, served from this origin |
| [0015](docs/adr/0015-login-limits-and-password-rules.md) | Login limits, password rules and password change |
| [0016](docs/adr/0016-visual-identity.md) | Visual identity: palette, fonts and illustration on top of Pico CSS |
| [0017](docs/adr/0017-editing-a-published-menu.md) | Editing a published menu within what its orders allow |
| [0018](docs/adr/0018-dish-accompaniments.md) | Accompaniments of a dish, included or priced |

## Current state

- [x] Project bootstrap (Spring Boot, Maven, Flyway, Docker Compose with Postgres)
- [x] `clients` migration
- [x] `Client` entity with domain invariants
- [x] Architecture decision records (0001 to 0004)
- [x] Unit tests for `Client`
- [x] Client repository, service and CRUD screens (admin, with unit and integration tests)
- [x] Dish catalog: price per size and allowed options (admin screens, with unit and integration tests)
- [x] Weekly menu: offerings per day, stock or pre-order, draft and publish (admin screens, with unit and integration tests)
- [x] Orders placed by the admin: immutable, price snapshot, stock checked with row locks, pay on the spot or noted on the account (admin screens, with unit and integration tests)
- [x] Order cancellation (separate record; charge and discounts reversed, payment kept as credit) and duplicating an order (admin screens, with unit and integration tests)
- [x] Discounts and courtesies (on the balance or on an order), promotional prices per day, clearance sales from a week's leftovers (admin screens, with unit and integration tests)
- [x] Client account ledger and balance calculation (payments and adjustments; admin screens, with unit and integration tests)
- [x] Authentication and authorization: e-mail login, ADMIN / CLIENT roles on URLs and services, access links to create a login or reset a password, sessions ended on deactivation (with unit and integration tests)
- [x] Customer area: balance, statement without internal reasons, orders with "Retirei" and cancel until the deadline; admin queue of orders without answer (with unit and integration tests)
- [x] Customers placing their own orders: ordering window per sale mode, debt limit, always noted on the account (service, with unit and integration tests)
- [x] Customer ordering screen: pick a day, choose meals, review the total and confirm; refused if prices changed since the review (with unit, integration and WebMvc tests)
- [x] Mobile-first layout for the customer area and login (Pico.css, checked at phone width in light and dark mode)
- [x] Login limits per e-mail and network, refusal of common passwords and password change (with unit, integration and WebMvc tests)
- [x] Same layout for the admin screens, with a shared menu
- [x] Visual identity (palette, fonts, illustration, light and dark) on the login pages and the customer area
- [x] Visual identity: finish the admin screens
- [x] Editing a published menu within what its orders allow, and closing the sales of an offering
- [x] Accompaniments of a dish, included or charged as extras
- [x] The day's production split by options and accompaniments, with who ordered
- [x] Access link copied or sent on WhatsApp from the client list
- [x] Browser tests of the main flows, with accessibility checks
- [x] Production stack (image, PostgreSQL and Caddy with Docker Compose), smoke tested in CI
- [ ] Push reminders before the deadline (Web Push)
- [ ] Pix and credit card payments through Mercado Pago, Pix first (QR code, signed webhook, confirmation by querying the provider) ([ADR-0019](docs/adr/0019-online-payments.md), [ADR-0020](docs/adr/0020-mercado-pago-as-payment-provider.md))
- [ ] Privacy and data use notice for customers, including the e-mail sent to Mercado Pago with each payment ([ADR-0020](docs/adr/0020-mercado-pago-as-payment-provider.md))
- [ ] Deployment (planned: AWS Lightsail with Docker Compose, daily `pg_dump` backups to S3)
- [ ] Event sourcing experiment with Axon Framework (separate branch)

## Running locally

Requirements: JDK 25, Docker.

```bash
docker compose up -d
./mvnw spring-boot:run
```

On Windows PowerShell, use `.\mvnw.cmd spring-boot:run`.

To run the tests, use `./mvnw test` (or `.\mvnw.cmd test`). Docker must be running: the integration tests start a throwaway PostgreSQL with Testcontainers, separate from the compose database and from the same image as production. `./mvnw verify` also writes the coverage report to `target/site/jacoco` and fails if coverage drops below the minimum in `pom.xml`; CI runs this one.

The browser tests run apart, with `./mvnw test -Pbrowser`: Playwright opens the running application in the Chrome installed on the machine, at phone size, and goes through the customer's order and the admin forms that depend on JavaScript. They need Docker too. axe checks the pages against WCAG 2.1 AA, in light and dark mode.

The Mercado Pago tests also run apart, with `./mvnw test -Pmercado-pago`: they create and query Pix payments in its test environment, to check what the other tests take from the documentation. They read the access token from `ACERTO_PAYMENTS_MERCADOPAGO_ACCESSTOKEN` and stop before creating anything if it does not belong to a test user. CI does not run them.

The Maven wrapper refuses a Maven download whose SHA-256 differs from `distributionSha256Sum` in `.mvn/wrapper/maven-wrapper.properties`. Dependabot updates the hash together with the Maven version and rewrites that file without comments, so keep notes about it here. On Linux and macOS the wrapper needs `unzip`: without it, it downloads the `.tar.gz` instead, which fails the check made for the `.zip`.

The compose file exposes Postgres on host port **5433** (to avoid clashing with a local Postgres on 5432). Flyway applies the migrations on startup.

The first admin is created at startup from environment variables, only while no admin exists. Set them before the first run (the password needs at least 10 characters and at most 72 bytes, and may not be a common password, the e-mail, or an obvious word dressed up with digits and symbols; see ADR-0015):

```bash
export ACERTO_ADMIN_EMAIL=admin@example.com
export ACERTO_ADMIN_PASSWORD='choose a long password'
```

In PowerShell: `$env:ACERTO_ADMIN_EMAIL = "admin@example.com"` and `$env:ACERTO_ADMIN_PASSWORD = "..."`. Then log in at `/login`. Admin screens: `/admin/clients`, `/admin/dishes`, `/admin/menus`, `/admin/orders` and `/admin/accounts`. To give a client access, use "Gerar link de acesso" on the client list and send the link; customers land on `/client`, place orders at `/client/order` and see their statement and orders. Orders left without an answer after the deadline are listed at `/admin/orders/unsettled`.

In production, run with the `prod` profile, which marks the session cookie `Secure` (HTTPS is mandatory). Access links are built from the request's host, so the proxy must pass on the original `Host`. The profile also reads the visitor's address and protocol from `X-Forwarded-For` and `X-Forwarded-Proto`, trusting only proxies on private addresses: the proxy must set both, and the application's own port must not be reachable from the internet, because login limits depend on the address. The database comes from `ACERTO_DB_URL`, `ACERTO_DB_USERNAME` and `ACERTO_DB_PASSWORD`, which have no defaults: without one of them the application stops at startup and names the ones missing. `/actuator/health` (with `/liveness` and `/readiness`) is public for the container's health check and answers only `UP` or `DOWN`; no other actuator endpoint is served. Security events (logins and failures with the address, password changes, access links issued and used) go to the `acerto.security` logger, by user or client id: never a typed e-mail, a password or a token. Logs go to standard output as one JSON object per line, in the Elastic Common Schema (ECS), without the banner.

To create Pix payments at Mercado Pago instead of the fake provider, set `ACERTO_PAYMENTS_PROVIDER=mercado-pago` and `ACERTO_PAYMENTS_MERCADOPAGO_ACCESSTOKEN` in the environment, with the access token of a **test** account: a production one creates real payments. Without the token the application stops at startup.

The business time zone (`acerto.time-zone`), the pre-order deadline (`acerto.menu.pre-order`: `days-before`, `closing-time`), how long access links last (`acerto.access-link.validity`), the login limits (`acerto.login-throttle`), the customer's deadline to cancel or confirm a pickup (`acerto.order.customer-deadline`) and the rules for customer orders (`acerto.order.customer-ordering`: `stock-cutoff`, `debt-limit`) are configured in `application.yaml`.

## Deploying

`deploy/compose.yaml` runs the application image (built from the `Dockerfile`), PostgreSQL and Caddy on one host. Caddy is the only service reachable from outside: it gets and renews the HTTPS certificate for the domain, redirects HTTP and does not serve `/actuator`. The application runs as a non-root user on a read-only filesystem. Copy `deploy/.env.example` to `deploy/.env`, fill it in, then, from `deploy/`:

```bash
docker compose up -d --build
```

Compose refuses to start without the domain or the database password. The first admin's e-mail and password are not checked: without them the application starts, but nobody can log in, and the log says so. Remove both from `.env` once the admin exists. Backups and a deploy pipeline are not there yet.

`deploy/smoke-test.sh` starts this stack on `localhost` with throwaway settings (never `deploy/.env`), checks it from outside (HTTPS redirect, security headers, `/actuator` hidden, the visitor's address in the log, JSON logs) and removes it. CI runs it on every pull request; it needs curl, Python 3 and ports 80 and 443 free.

## Continuous integration

GitHub Actions runs on every pull request, on `main` and once a week ([`ci.yml`](.github/workflows/ci.yml)):

- the build with all tests and the coverage minimum, and the browser tests apart;
- the application image: built, scanned (a high or critical vulnerability that has a fix fails the build) and smoke tested with the production stack;
- an audit of the workflows themselves and, on pull requests, a review of the vulnerabilities and licenses of new dependencies.

OpenSSF Scorecard runs in its own workflow. Dependabot proposes updates weekly, seven days after a release at the earliest, except security updates, which do not wait. Major PostgreSQL versions are left out, because they need a dump and restore.

## Data and privacy

Real customer data is never committed to this repository. Tests and examples use fictional data only.

## License

[MIT](LICENSE)
