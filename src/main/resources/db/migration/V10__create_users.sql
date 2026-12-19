-- Users who log in (ADR-0003, ADR-0010). Separate from clients: an ADMIN has no client, a CLIENT user
-- belongs to exactly one client and a client has at most one user. The e-mail is the login, stored in
-- lower case by the application and unique regardless of case here as well.
CREATE TABLE users (
    id              UUID            PRIMARY KEY,
    email           VARCHAR(254)    NOT NULL,
    password_hash   VARCHAR(100)    NOT NULL,
    role            VARCHAR(10)     NOT NULL,
    client_id       UUID            REFERENCES clients (id),
    CONSTRAINT      uq_users_client UNIQUE (client_id),
    CONSTRAINT      ck_users_role CHECK (
        (role = 'ADMIN' AND client_id IS NULL)
        OR (role = 'CLIENT' AND client_id IS NOT NULL)
    )
);

CREATE UNIQUE INDEX uq_users_email ON users (lower(email));
