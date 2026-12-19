package br.com.acerto.auth;

/** The chosen password breaks the policy. The message is meant for the user, in Portuguese. */
public class WeakPasswordException extends RuntimeException {

    public WeakPasswordException(String message) {
        super(message);
    }
}
