-- Single-use links that let a client choose a login or a new password (ADR-0010). Only the SHA-256
-- of the token is stored, so a copy of this table does not reveal live links. A link is open until
-- it is used, revoked (a newer link was issued) or expires.
CREATE TABLE access_links (
    id              UUID            PRIMARY KEY,
    client_id       UUID            NOT NULL REFERENCES clients (id),
    token_hash      VARCHAR(64)     NOT NULL,
    created_at      TIMESTAMP       NOT NULL,
    expires_at      TIMESTAMP       NOT NULL,
    used_at         TIMESTAMP,
    revoked_at      TIMESTAMP,
    CONSTRAINT      uq_access_links_token UNIQUE (token_hash),
    CONSTRAINT      ck_access_links_expiry CHECK (expires_at > created_at),
    CONSTRAINT      ck_access_links_closed_once CHECK (used_at IS NULL OR revoked_at IS NULL)
);

CREATE INDEX ix_access_links_client ON access_links (client_id);
