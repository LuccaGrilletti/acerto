package br.com.acerto.auth;

/** Another user already logs in with this e-mail. */
public class DuplicateEmailException extends RuntimeException {

    public DuplicateEmailException(String email) {
        super("E-mail already in use: " + email);
    }
}
