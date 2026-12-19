package br.com.acerto.client;

import java.util.UUID;

/**
 * Published when a client is deactivated, so other parts (the client's login sessions) can react
 * without ClientService depending on them.
 */
public record ClientDeactivated(UUID clientId) {
}
