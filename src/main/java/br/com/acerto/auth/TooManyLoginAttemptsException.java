package br.com.acerto.auth;

import org.springframework.security.core.AuthenticationException;

/** A login refused before looking at the password, because a limit of failures was reached (ADR-0015). */
class TooManyLoginAttemptsException extends AuthenticationException {

    TooManyLoginAttemptsException() {
        super("Too many login attempts");
    }
}
