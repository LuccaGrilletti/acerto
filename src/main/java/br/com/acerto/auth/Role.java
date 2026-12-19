package br.com.acerto.auth;

/** What a user may do (ADR-0003). Stored by name, so renaming a constant needs a migration. */
public enum Role {
    /** The family running the business: every admin screen. */
    ADMIN,
    /** A customer: only their own data, in the customer area. */
    CLIENT;

    /** The authority Spring Security checks with {@code hasRole}. */
    public String authority() {
        return "ROLE_" + name();
    }
}
