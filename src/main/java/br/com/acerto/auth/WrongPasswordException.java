package br.com.acerto.auth;

/** The current password given to confirm a password change is not the user's. */
public class WrongPasswordException extends RuntimeException {

    public WrongPasswordException() {
        super("Wrong current password");
    }
}
