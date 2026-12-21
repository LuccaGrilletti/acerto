package br.com.acerto.order;

/**
 * Where the rules for customer orders come from. Today they are fixed in configuration; the admin
 * settings screen will provide them from the database, and callers already ask for the current
 * rules on every operation, so that change stays behind this interface.
 */
public interface CustomerOrderingSettings {

    /** The rules in force now; ask once per operation so every check in it sees the same values. */
    CustomerOrderingPolicy current();
}
