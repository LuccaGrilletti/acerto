package br.com.acerto.auth;

import java.util.UUID;

/** A deactivated client gets no access link: they cannot log in until reactivated (ADR-0010). */
public class InactiveClientException extends RuntimeException {

    public InactiveClientException(UUID clientId) {
        super("Client is deactivated: " + clientId);
    }
}
